package com.evanlink.article;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.test.util.ReflectionTestUtils;
import com.evanlink.controller.ArticleController;
import com.evanlink.service.*;
import com.evanlink.repository.ArticleRepository;
import com.evanlink.model.*;
import com.evanlink.dto.*;
import java.util.*;
import java.lang.reflect.Proxy;
import jakarta.servlet.http.Cookie;

class ArticleVisibilityTest {
    Article article() {var a=new Article();a.setId(1L);a.setSlug("private-article");a.setTitle("Hidden title");a.setContent("Hidden body");a.setStatus(ArticleStatus.ARCHIVED);return a;}
    ArticleService service(Article article) {
        var repository=(ArticleRepository)Proxy.newProxyInstance(getClass().getClassLoader(),new Class[]{ArticleRepository.class},(p,m,a)->switch(m.getName()) {
            case "findBySlugAndDeletedFalse","findById" -> Optional.of(article);
            case "save" -> a[0];
            default -> throw new AssertionError(m.getName());
        });
        var service=new ArticleService();ReflectionTestUtils.setField(service,"articleRepository",repository);return service;
    }
    ArticleController controller(ArticleService service) {
        var controller=new ArticleController();ReflectionTestUtils.setField(controller,"articleService",service);
        var auth=new AdminAuthService(){@Override public boolean isValidToken(String token){return "owner".equals(token);}};
        ReflectionTestUtils.setField(controller,"adminAuthService",auth);return controller;
    }
    @Test void hiddenAndDraftDetailsArePrivateAndCanBeReopened() throws Exception {
        var article=article();var service=service(article);var mvc=MockMvcBuilders.standaloneSetup(controller(service)).build();
        mvc.perform(get("/api/articles/private-article")).andExpect(status().isNotFound()).andExpect(header().string("Cache-Control","private, no-store"));
        mvc.perform(get("/api/articles/private-article").cookie(new Cookie(AdminAuthService.ADMIN_COOKIE_NAME,"owner"))).andExpect(status().isOk()).andExpect(jsonPath("$.content").value("Hidden body"));
        article.setStatus(ArticleStatus.DRAFT);mvc.perform(get("/api/articles/private-article")).andExpect(status().isNotFound());
        service.setVisibility(1L,true);mvc.perform(get("/api/articles/private-article")).andExpect(status().isOk());
        service.setVisibility(1L,false);assertEquals("Hidden body",article.getContent());assertFalse(article.getDeleted());
        mvc.perform(get("/api/articles/private-article")).andExpect(status().isNotFound());
    }
    @Test void guestStatusParameterCannotReadHiddenList() throws Exception {
        var received=new ArrayList<String>();
        var service=new ArticleService(){@Override public PageResponse<ArticleResponse> searchArticles(String keyword,Long categoryId,List<Long> tags,String status,int page,int size){received.add(status);return new PageResponse<>(List.of(),page,size,0L);}};
        var mvc=MockMvcBuilders.standaloneSetup(controller(service)).build();
        for(String value:List.of("ALL","ARCHIVED","DRAFT"))mvc.perform(get("/api/articles").param("status",value)).andExpect(status().isOk());
        assertEquals(List.of("PUBLISHED","PUBLISHED","PUBLISHED"),received);
        mvc.perform(get("/api/articles").param("status","ALL").cookie(new Cookie(AdminAuthService.ADMIN_COOKIE_NAME,"owner"))).andExpect(status().isOk());
        assertEquals("ALL",received.get(3));
    }
    @Test void onlyOwnerCanChangeVisibilityAndCustomHeaderIsRequired() throws Exception {
        var article=article();var mvc=MockMvcBuilders.standaloneSetup(controller(service(article))).build();
        mvc.perform(patch("/api/articles/1/visibility").contentType("application/json").content("{\"visible\":true}")).andExpect(status().isUnauthorized());
        mvc.perform(patch("/api/articles/1/visibility").cookie(new Cookie(AdminAuthService.ADMIN_COOKIE_NAME,"owner")).contentType("application/json").content("{\"visible\":true}")).andExpect(status().isForbidden());
        mvc.perform(patch("/api/articles/1/visibility").cookie(new Cookie(AdminAuthService.ADMIN_COOKIE_NAME,"owner")).header("X-Blog-Request","1").contentType("application/json").content("{\"visible\":true}")).andExpect(status().isOk());
        assertEquals(ArticleStatus.PUBLISHED,article.getStatus());
    }
}
