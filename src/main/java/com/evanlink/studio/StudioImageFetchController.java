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
        if(domains.stream().noneMatch(d->host.equals(d)||host.endsWith("."+d)))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"尚未支持该图片域名："+host);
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
            URI uri=validate(body.url());
            for(int hops=0;;hops++){
                connection=(HttpURLConnection)uri.toURL().openConnection();
                connection.setInstanceFollowRedirects(false);
                connection.setConnectTimeout(10000);
                connection.setReadTimeout(60000);
                int status=connection.getResponseCode();
                if(status==200)break;
                if(status>=300 && status<400 && hops<3 && connection.getHeaderField("Location")!=null){
                    URI next=uri.resolve(connection.getHeaderField("Location"));
                    connection.disconnect();
                    uri=validate(next.toString());
                    continue;
                }
                String reason=switch(status){
                    case 401,403 -> "图片供应商拒绝读取该链接（"+status+"）";
                    case 404,410 -> "图片供应商已移除该文件或链接已失效";
                    default -> "图片供应商取图失败（HTTP "+status+"）";
                };
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,reason);
            }
            int limit=20*1024*1024;
            if(connection.getContentLengthLong()>limit)throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE,"原图超过 20 MB");
            byte[] bytes;
            try(var in=connection.getInputStream()){bytes=in.readNBytes(limit+1);}
            if(bytes.length>limit)throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE,"原图超过 20 MB");
            String type=detectType(bytes);
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.parseMediaType(type))
                .header("X-Content-Type-Options","nosniff").body(bytes);
        }catch(IOException failure){
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"服务器无法连接或读取图片来源，请检查原图链接");
        }finally{if(connection!=null)connection.disconnect();slot.release();}
    }
    // CDN 可能返回通用二进制类型，按实际图片签名识别。
    static String detectType(byte[] bytes){
        if(bytes.length>=8 && Arrays.equals(Arrays.copyOf(bytes,8),new byte[]{(byte)137,80,78,71,13,10,26,10}))return "image/png";
        if(bytes.length>=3 && bytes[0]==(byte)255 && bytes[1]==(byte)216 && bytes[2]==(byte)255)return "image/jpeg";
        if(bytes.length>=12 && new String(bytes,0,4,java.nio.charset.StandardCharsets.US_ASCII).equals("RIFF")
            && new String(bytes,8,4,java.nio.charset.StandardCharsets.US_ASCII).equals("WEBP"))return "image/webp";
        throw new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE,"图片来源未返回有效的 PNG、JPEG 或 WebP 文件");
    }
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<?> error(ResponseStatusException ex){
        return ResponseEntity.status(ex.getStatusCode()).cacheControl(CacheControl.noStore()).body(Map.of("message",Objects.requireNonNullElse(ex.getReason(),"读取失败")));
    }
}
