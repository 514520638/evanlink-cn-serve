package com.evanlink.controller;

import com.evanlink.dto.*;
import com.evanlink.service.AdminAuthService;
import com.evanlink.service.ArticleService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.Cookie;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.NoSuchElementException;

@RestController
@RequestMapping("/api/articles")
public class ArticleController {

    private static final Logger logger = LoggerFactory.getLogger(ArticleController.class);
    private static final int DEFAULT_PAGE_SIZE = 10;

    @Autowired
    private ArticleService articleService;

    @Autowired
    private AdminAuthService adminAuthService;

    @GetMapping
    public ResponseEntity<PageResponse<ArticleResponse>> searchArticles(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Long categoryId,
            @RequestParam(required = false) String tagIds,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "" + DEFAULT_PAGE_SIZE) int pageSize,
            HttpServletRequest request, jakarta.servlet.http.HttpServletResponse response
    ) {
        response.setHeader("Cache-Control", "private, no-store");
        boolean owner = isAuthorized(request.getHeader("Authorization"), request);
        return ResponseEntity.ok(articleService.searchArticles(keyword, categoryId, parseIds(tagIds), owner ? status : "PUBLISHED", page, pageSize));
    }

    @GetMapping("/filters")
    public ResponseEntity<ArticleFiltersResponse> getFilters() {
        return ResponseEntity.ok(articleService.getFilters());
    }

    @GetMapping("/categories")
    public ResponseEntity<List<ArticleCategoryResponse>> getCategories() {
        return ResponseEntity.ok(articleService.getCategories());
    }

    @GetMapping("/tags")
    public ResponseEntity<List<TagResponse>> getTags() {
        return ResponseEntity.ok(articleService.getTags());
    }

    @GetMapping("/{slug}")
    public ResponseEntity<ArticleResponse> getArticle(@PathVariable String slug, HttpServletRequest request, jakarta.servlet.http.HttpServletResponse response) {
        response.setHeader("Cache-Control", "private, no-store");
        try {
            return ResponseEntity.ok(articleService.getBySlug(slug, isAuthorized(request.getHeader("Authorization"), request)));
        } catch (NoSuchElementException ex) {
            return ResponseEntity.notFound().build();
        }
    }

    public record VisibilityRequest(Boolean visible) {}

    @PatchMapping("/{id}/visibility")
    public ResponseEntity<?> visibility(@PathVariable Long id, @RequestBody VisibilityRequest body, HttpServletRequest request) {
        if (!isAuthorized(request.getHeader("Authorization"), request)) return ResponseEntity.status(401).body(Collections.singletonMap("message", "请先登录后再管理文章"));
        if (!"1".equals(request.getHeader("X-Blog-Request")) || "cross-site".equals(request.getHeader("Sec-Fetch-Site"))) return ResponseEntity.status(403).build();
        if (body.visible() == null) return ResponseEntity.badRequest().body(Collections.singletonMap("message", "请指定公开状态"));
        try { return ResponseEntity.ok().header("Cache-Control", "no-store").body(articleService.setVisibility(id, body.visible())); }
        catch (NoSuchElementException error) { return ResponseEntity.notFound().build(); }
    }

    @PostMapping
    public ResponseEntity<?> createArticle(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            HttpServletRequest httpRequest,
            @RequestBody ArticleSaveRequest request
    ) {
        if (!isAuthorized(authorization, httpRequest)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(Collections.singletonMap("message", "请先登录后再管理文章"));
        }
        try {
            return ResponseEntity.ok(articleService.create(request));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Collections.singletonMap("message", ex.getMessage()));
        } catch (Exception ex) {
            logger.error("Create article failed", ex);
            return ResponseEntity.internalServerError().body(Collections.singletonMap("message", "保存文章失败"));
        }
    }

    @PutMapping("/{id}")
    public ResponseEntity<?> updateArticle(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            HttpServletRequest httpRequest,
            @PathVariable Long id,
            @RequestBody ArticleSaveRequest request
    ) {
        if (!isAuthorized(authorization, httpRequest)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(Collections.singletonMap("message", "请先登录后再管理文章"));
        }
        try {
            return ResponseEntity.ok(articleService.update(id, request));
        } catch (NoSuchElementException ex) {
            return ResponseEntity.notFound().build();
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Collections.singletonMap("message", ex.getMessage()));
        } catch (Exception ex) {
            logger.error("Update article failed, id={}", id, ex);
            return ResponseEntity.internalServerError().body(Collections.singletonMap("message", "保存文章失败"));
        }
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteArticle(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            HttpServletRequest httpRequest,
            @PathVariable Long id
    ) {
        if (!isAuthorized(authorization, httpRequest)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        try {
            articleService.delete(id);
            return ResponseEntity.noContent().build();
        } catch (NoSuchElementException ex) {
            return ResponseEntity.notFound().build();
        }
    }

    @PostMapping("/{slug}/view")
    public ResponseEntity<Void> incrementViews(@PathVariable String slug) {
        articleService.incrementViews(slug);
        return ResponseEntity.noContent().build();
    }

    private List<Long> parseIds(String raw) {
        if (raw == null || raw.isBlank()) {
            return Collections.emptyList();
        }
        return Arrays.stream(raw.split(","))
            .map(String::trim)
            .filter(item -> !item.isEmpty())
            .map(Long::valueOf)
            .toList();
    }

    private boolean isAuthorized(String authorization, HttpServletRequest request) {
        return adminAuthService.isValidAuthorization(authorization)
            || adminAuthService.isValidToken(getAdminCookieValue(request));
    }

    private String getAdminCookieValue(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (AdminAuthService.ADMIN_COOKIE_NAME.equals(cookie.getName())) {
                return cookie.getValue();
            }
        }
        return null;
    }
}
