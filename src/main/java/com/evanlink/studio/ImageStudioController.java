package com.evanlink.studio;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.env.Environment;
import org.springframework.web.bind.annotation.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.concurrent.Semaphore;

/** 同源图片工作室。只向固定的供应商地址发起一次请求，逐块转发结果。 */
@RestController
@RequestMapping("/api/image-studio")
public class ImageStudioController {
    private final Environment env;
    private final ObjectMapper json;
    private final Semaphore capacity = new Semaphore(1);

    public ImageStudioController(Environment env, ObjectMapper json) {
        this.env = env;
        this.json = json;
    }

    @PostMapping(consumes="application/json")
    public void generate(HttpServletRequest req, HttpServletResponse res) throws IOException {
        res.setHeader("Cache-Control","no-store");
        res.setHeader("X-Accel-Buffering","no");
        if (!"1".equals(req.getHeader("X-Studio-Request")) || "cross-site".equals(req.getHeader("Sec-Fetch-Site"))) {
            error(res,403,"请求来源无效"); return;
        }
        String key = env.getProperty("MINIMAX_IMAGE_API_KEY","");
        if (key.isBlank()) { error(res,503,"工作室尚未配置图像 API 密钥"); return; }
        if (!capacity.tryAcquire()) { error(res,429,"工作室正在生成图片，请稍后再试"); return; }
        HttpURLConnection connection = null;
        try {
            int limit = 12 * 1024 * 1024;
            byte[] bytes = req.getInputStream().readNBytes(limit+1);
            if (bytes.length>limit) {error(res,413,"参考图过大，请缩小后再试"); return;}
            JsonNode body = json.readTree(bytes);
            validate(body);
            boolean edit = body.has("images");
            URL endpoint = URI.create("https://api.minimax.cn/v1/images/"+(edit?"edits":"generations")).toURL();
            connection = (HttpURLConnection)endpoint.openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(150000);
            connection.setRequestProperty("Authorization","Bearer "+key);
            connection.setRequestProperty("Content-Type","application/json");
            connection.setFixedLengthStreamingMode(bytes.length);
            try(var out=connection.getOutputStream()){out.write(bytes);}
            int status=connection.getResponseCode();
            if(status!=200){
                error(res,status>=400 && status<600?status:502,switch(status){
                    case 401,403 -> "请检查后端密钥及 H3-Image 权限";
                    case 402 -> "图像服务额度不足";
                    case 429 -> "图像服务繁忙或已达到额度限制";
                    case 400,422 -> "图像服务拒绝了输入，请检查尺寸、参考图或提示词";
                    default -> "图像服务未返回结果，请核对用量后再试";
                }); return;
            }
            res.setContentType(body.path("stream").asBoolean(false)?"text/event-stream":"application/json");
            try(var input=connection.getInputStream()){
                var out=res.getOutputStream();
                byte[] buffer=new byte[16384];
                int count;
                while((count=input.read(buffer))!=-1){out.write(buffer,0,count);out.flush();}
            }
        } catch(IllegalArgumentException | com.fasterxml.jackson.core.JsonProcessingException e){
            error(res,400,"图片参数无效："+(e instanceof IllegalArgumentException?e.getMessage():"JSON 格式错误"));
        } catch(IOException e){
            if(!res.isCommitted())error(res,502,"图像服务连接中断，可能已计费，请核对用量后再试");
        } finally {
            if(connection!=null)connection.disconnect();
            capacity.release();
        }
    }
    private void error(HttpServletResponse res,int status,String message)throws IOException{
        res.setStatus(status);res.setContentType("application/json;charset=UTF-8");
        json.writeValue(res.getOutputStream(),java.util.Map.of("message",message));
    }
    static void validate(JsonNode body){
        require(body instanceof ObjectNode,"缺少参数");
        Set<String> allowed=Set.of("model","prompt","images","n","size","aspect_ratio","area","output_format","output_compression","response_format","stream","aigc_watermark","disable_prompt_enhanced");
        body.fieldNames().forEachRemaining(k->require(allowed.contains(k),"未知字段"));
        require(Set.of("MiniMax-H3-Image","MiniMax-H3-Image-Highspeed").contains(body.path("model").asText()),"模型");
        String prompt=body.path("prompt").asText("").strip();
        require(body.path("prompt").isTextual()&&!prompt.isEmpty()&&prompt.codePointCount(0,prompt.length())<=32000,"提示词");
        for(String flag:java.util.List.of("stream","aigc_watermark","disable_prompt_enhanced"))
            require(!body.has(flag)||body.path(flag).isBoolean(),"开关");
        int n=integer(body,"n",1,1,10);
        integer(body,"output_compression",95,0,100);
        String format=body.path("output_format").asText("jpeg");
        require(Set.of("png","jpeg","webp","jpg").contains(format),"图片格式");
        String response=body.path("response_format").asText("url");
        require(Set.of("url","b64_json").contains(response),"返回格式");
        require(!body.path("stream").asBoolean()||response.equals("url"),"逐张返回需要 URL");
        String size=body.path("size").asText("auto");
        long pixels;
        if(size.equals("auto")){
            String area=body.path("area").asText("4K");
            require(Set.of("1K","2K","4K").contains(area),"分辨率");
            int edge=Integer.parseInt(area.substring(0,1))*1024;
            pixels=(long)edge*edge;
            String ratio=body.path("aspect_ratio").asText("auto");
            if(ratio.equals("auto"))require(!body.path("disable_prompt_enhanced").asBoolean(),"关闭提示词增强后须指定比例");
            else {
                require(ratio.matches("[1-9][0-9]{0,2}:[1-9][0-9]{0,2}"),"比例");
                String[] r=ratio.split(":");int x=Integer.parseInt(r[0]),y=Integer.parseInt(r[1]);
                require(x<=300&&y<=300&&x<=3*y&&y<=3*x,"比例");
            }
        }else{
            require(size.matches("[1-9][0-9]{0,4}x[1-9][0-9]{0,4}")&&!body.has("area")&&!body.has("aspect_ratio"),"自定义尺寸");
            String[] s=size.split("x");long w=Long.parseLong(s[0]),h=Long.parseLong(s[1]);pixels=w*h;
            require(pixels>=655360&&pixels<=20000000&&w<=3*h&&h<=3*w,"尺寸超出范围");
        }
        if(response.equals("b64_json"))require(n*pixels<=(format.equals("png")?20000000:80000000),"Base64 总像素过大，请改用 URL");
        if(body.has("images")){
            var refs=body.path("images");
            require(!body.has("disable_prompt_enhanced")&&refs.isArray()&&refs.size()>0&&refs.size()<=16,"编辑参考图");
            for(var ref:refs){
                String url=ref.path("image_url").asText("");
                require(ref.isObject()&&ref.size()==1&&(url.startsWith("https://")||url.startsWith("mm_file://")||url.startsWith("data:image/")),"参考图地址");
            }
        }
    }
    private static int integer(JsonNode obj,String key,int fallback,int min,int max){
        if(!obj.has(key))return fallback;
        var v=obj.path(key);require(v.isIntegralNumber()&&v.canConvertToInt()&&v.intValue()>=min&&v.intValue()<=max,key);
        return v.intValue();
    }
    private static void require(boolean ok,String message){if(!ok)throw new IllegalArgumentException(message);}
}
