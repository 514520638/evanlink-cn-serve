package com.evanlink.studio;

import com.evanlink.service.AdminAuthService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.io.IOException;
import java.net.*;
import java.util.*;
import java.util.concurrent.Semaphore;

/** 本人保存外链作品时从服务器取图，浏览器只请求本站接口。 */
@RestController
@RequestMapping("/api/image-studio/source")
public class StudioImageFetchController {
    private final AdminAuthService auth;
    private final Semaphore slot=new Semaphore(1);
    public StudioImageFetchController(AdminAuthService auth){this.auth=auth;}
    public record Source(String url) {}
    static URI validate(String value)throws IOException {
        if(value==null||value.length()>8192)throw new IOException();
        URI uri;
        try{uri=URI.create(value);}catch(IllegalArgumentException e){throw new IOException();}
        String host=uri.getHost();
        if(!"https".equals(uri.getScheme())||host==null||uri.getUserInfo()!=null||uri.getFragment()!=null||(uri.getPort()!=-1&&uri.getPort()!=443))throw new IOException();
        var domains=List.of("minimax.chat","minimax.io","minimax.cn","minimaxi.com","volces.com","byteimg.com");
        if(domains.stream().noneMatch(d->host.equals(d)||host.endsWith("."+d)))throw new IOException();
        for(var ip:InetAddress.getAllByName(host))
            if(ip.isAnyLocalAddress()||ip.isLoopbackAddress()||ip.isSiteLocalAddress()||ip.isLinkLocalAddress()||ip.isMulticastAddress())throw new IOException();
        return uri;
    }
    @PostMapping
    public ResponseEntity<byte[]> fetch(@RequestBody Source body,HttpServletRequest req)throws IOException {
        boolean owner=auth.isValidAuthorization(req.getHeader("Authorization"))||
            (req.getCookies()!=null&&Arrays.stream(req.getCookies()).anyMatch(c->AdminAuthService.ADMIN_COOKIE_NAME.equals(c.getName())&&auth.isValidToken(c.getValue())));
        if(!owner)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"请先登录博客管理员");
        if(!"1".equals(req.getHeader("X-Studio-Request"))||"cross-site".equals(req.getHeader("Sec-Fetch-Site")))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if(!slot.tryAcquire())throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"正在读取图片，请稍后重试");
        HttpURLConnection connection=null;
        try{
            connection=(HttpURLConnection)validate(body.url()).toURL().openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(10000);connection.setReadTimeout(60000);
            if(connection.getResponseCode()!=200)throw new IOException();
            String type=Objects.requireNonNullElse(connection.getContentType(),"").split(";")[0].trim();
            if(!Set.of("image/png","image/jpeg","image/webp").contains(type))throw new IOException();
            int limit=20*1024*1024;
            if(connection.getContentLengthLong()>limit)throw new IOException();
            byte[] bytes;
            try(var in=connection.getInputStream()){bytes=in.readNBytes(limit+1);}
            if(bytes.length==0||bytes.length>limit)throw new IOException();
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.parseMediaType(type))
                .header("X-Content-Type-Options","nosniff").body(bytes);
        }catch(IOException failure){
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"原图已过期、地址不受支持或读取失败，请重新生成或下载后上传");
        }finally{if(connection!=null)connection.disconnect();slot.release();}
    }
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<?> error(ResponseStatusException ex){
        return ResponseEntity.status(ex.getStatusCode()).cacheControl(CacheControl.noStore()).body(Map.of("message",Objects.requireNonNullElse(ex.getReason(),"读取失败")));
    }
}
