package com.evanlink.service;

import com.evanlink.repository.UserInfoRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class VerificationService {

    @org.springframework.beans.factory.annotation.Value("${RESUME_ACCESS_CODE:}")
    private String accessCode;

    @Autowired
    private UserInfoRepository userInfoRepository;

    /**
     * 验证手机号格式（中国大陆手机号）
     */
    public boolean isValidPhoneNumber(String phoneNumber) {
        if (phoneNumber == null || phoneNumber.isEmpty()) {
            return false;
        }
        // 中国大陆手机号正则：1开头，第二位是3-9，共11位数字
        String regex = "^1[3-9]\\d{9}$";
        return phoneNumber.matches(regex);
    }

    /**
     * 验证密码
     */
    public boolean isValidPassword(String password) {
        if(accessCode==null || accessCode.isBlank())throw new org.springframework.web.server.ResponseStatusException(
            org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,"简历准许码尚未配置，请联系作者或使用分享链接");
        return password != null && password.length()<=256 && java.security.MessageDigest.isEqual(
            password.getBytes(java.nio.charset.StandardCharsets.UTF_8),accessCode.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /**
     * 获取简历URL
     */
    public String getResumeUrl() {
        return userInfoRepository.findFirstByOrderByIdAsc()
            .map(userInfo -> userInfo.getResumeUrl())
            .filter(url -> { try { var uri=java.net.URI.create(url);return ("https".equalsIgnoreCase(uri.getScheme())||"http".equalsIgnoreCase(uri.getScheme()))&&uri.getHost()!=null&&uri.getUserInfo()==null; } catch(IllegalArgumentException ex) {return false;} })
            .orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,"请先在管理后台配置有效的简历链接"));
    }
}
