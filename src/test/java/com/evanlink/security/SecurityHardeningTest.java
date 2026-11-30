package com.evanlink.security;

import com.evanlink.controller.*;
import com.evanlink.model.*;
import com.evanlink.service.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.*;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class SecurityHardeningTest {
 AdminAuthService auth() {var a=new AdminAuthService();ReflectionTestUtils.setField(a,"adminUsername","test-admin");ReflectionTestUtils.setField(a,"adminPassword","test-only-password");return a;}
 VerificationService verification() {
  var service=new VerificationService();ReflectionTestUtils.setField(service,"accessCode","test-resume-code");
  var user=new UserInfo();user.setResumeUrl("https://example.invalid/resume");
  var repository=(com.evanlink.repository.UserInfoRepository)java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),new Class[]{com.evanlink.repository.UserInfoRepository.class},(p,m,a)->Optional.of(user));
  ReflectionTestUtils.setField(service,"userInfoRepository",repository);return service;
 }
 VerificationController controller(List<ResumeRecord> records) {
  var c=new VerificationController();ReflectionTestUtils.setField(c,"verificationService",verification());ReflectionTestUtils.setField(c,"adminAuthService",auth());
  var share=new ResumeShareTokenService();ReflectionTestUtils.setField(share,"adminPassword","test-only-password");ReflectionTestUtils.setField(c,"resumeShareTokenService",share);
  ReflectionTestUtils.setField(c,"resumeRecordService",new ResumeRecordService(){public ResumeRecord save(ResumeRecord r){records.add(r);return r;}});return c;
 }
 @Test void publicProfileRetainsContactButDoesNotLeakResume()throws Exception {
  var user=new UserInfo();user.setWechat("synthetic-wechat");user.setPhoneNumber("synthetic-phone");user.setResumeUrl("https://example.invalid/private");
  var c=new UserInfoController();ReflectionTestUtils.setField(c,"userInfoService",new UserInfoService(){public boolean isNewVisitor(String ip){return false;}public void recordClientIp(String ip){}public Optional<UserInfo> getUserInfo(){return Optional.of(user);}});
  var r=MockMvcBuilders.standaloneSetup(c).build().perform(MockMvcRequestBuilders.get("/api/user_info")).andReturn().getResponse();
  assertEquals(200,r.getStatus());assertTrue(r.getContentAsString().contains("synthetic-wechat"));assertTrue(r.getContentAsString().contains("synthetic-phone"));assertFalse(r.getContentAsString().contains("example.invalid"));
 }
 @Test void correctCodeOpensConfiguredResumeWithoutPersistingCode()throws Exception {
  var records=new ArrayList<ResumeRecord>();var mvc=MockMvcBuilders.standaloneSetup(controller(records)).build();
  var r=mvc.perform(MockMvcRequestBuilders.post("/api/resume/verify").contentType("application/json").content("{\"phone_number\":\"13800000000\",\"name_apply\":\"test\",\"password\":\"test-resume-code\"}")).andReturn().getResponse();
  assertEquals(200,r.getStatus());assertTrue(r.getContentAsString().contains("https://example.invalid/resume"));assertEquals(1,records.size());assertNull(records.get(0).getPassword());
 }
 @Test void wrongCodeDoesNotRevealResumeOrPersistPassword()throws Exception {
  var records=new ArrayList<ResumeRecord>();var mvc=MockMvcBuilders.standaloneSetup(controller(records)).build();
  var r=mvc.perform(MockMvcRequestBuilders.post("/api/resume/verify").contentType("application/json").content("{\"phone_number\":\"13800000000\",\"name_apply\":\"test\",\"password\":\"wrong-code\"}")).andReturn().getResponse();
  assertFalse(r.getContentAsString().contains("example.invalid"));assertNull(records.get(0).getPassword());
 }
 @Test void adminAndSharedAccessStillOpenExistingUrl()throws Exception {
  var mvc=MockMvcBuilders.standaloneSetup(controller(new ArrayList<>())).build();
  assertEquals(401,mvc.perform(MockMvcRequestBuilders.post("/api/resume/verify/admin-open")).andReturn().getResponse().getStatus());
  String token=auth().login("test-admin","test-only-password").orElseThrow();
  var opened=mvc.perform(MockMvcRequestBuilders.post("/api/resume/verify/admin-open").cookie(new jakarta.servlet.http.Cookie(AdminAuthService.ADMIN_COOKIE_NAME,token))).andReturn().getResponse();
  assertTrue(opened.getContentAsString().contains("https://example.invalid/resume"));
  var share=new ResumeShareTokenService();ReflectionTestUtils.setField(share,"adminPassword","test-only-password");
  var r=mvc.perform(MockMvcRequestBuilders.post("/api/resume/verify/share-token/check").contentType("application/json").content("{\"token\":\""+share.createToken()+"\"}")).andReturn().getResponse();assertTrue(r.getContentAsString().contains("https://example.invalid/resume"));
 }
 @Test void accessCodeHasNoSourceFallback(){assertThrows(org.springframework.web.server.ResponseStatusException.class,()->new VerificationService().isValidPassword("anything"));}
 @Test void loginLimitCannotBeResetWithForgedForwardedHeaders()throws Exception {
  var filter=new LoginRateLimitFilter();
  for(int i=0;i<11;i++){var req=new MockHttpServletRequest("POST","/api/admin/login");req.setRemoteAddr("127.0.0.1");req.addHeader("X-Forwarded-For","203.0.113."+i);var response=new MockHttpServletResponse();filter.doFilter(req,response,new MockFilterChain());assertEquals(i<10?200:429,response.getStatus());}
 }
 @Test void recordSerializationNeverReturnsPasswords()throws Exception {var record=new ResumeRecord();record.setPassword("synthetic-secret");assertFalse(new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(record).contains("synthetic-secret"));}
}
