package com.evanlink.security;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.stereotype.Component;
import org.springframework.core.annotation.Order;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;
import java.util.*;

/** 单实例登录限速；不采信客户端可伪造的 X-Forwarded-For。 */
@Component
@Order(1)
public class LoginRateLimitFilter extends OncePerRequestFilter {
    private record Window(long expires,int count) {}
    private final Map<String,Window> windows=new HashMap<>();
    synchronized boolean allow(String key,int limit,long now) {
        windows.entrySet().removeIf(e->e.getValue().expires<=now);
        Window w=windows.get(key);
        if(w==null && windows.size()>=10000)return false;
        if(w!=null && w.count>=limit)return false;
        windows.put(key,new Window(w==null?now+60000:w.expires,w==null?1:w.count+1));return true;
    }
    @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain)throws ServletException,IOException {
        response.setHeader("X-Content-Type-Options","nosniff");
        response.setHeader("Referrer-Policy","no-referrer");
        String path=request.getRequestURI();
        if(path.startsWith("/api/admin")||path.startsWith("/api/resume/verify"))response.setHeader("Cache-Control","private, no-store");
        if("POST".equals(request.getMethod()) && (path.equals("/api/admin/login")||path.equals("/api/resume/verify")||path.equals("/api/resume/verify/share-token/check"))) {
            long now=System.currentTimeMillis();
            if(!allow("global:"+path,60,now)||!allow(path+":"+request.getRemoteAddr(),10,now)) {
                response.setStatus(429);response.setHeader("Retry-After","60");response.setContentType("application/json;charset=UTF-8");
                response.getWriter().write("{\"message\":\"请求过于频繁，请一分钟后再试\"}");return;
            }
        }
        chain.doFilter(request,response);
    }
}
