package com.evanlink.studio;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ImageStudioTest {
    final ObjectMapper mapper=new ObjectMapper();
    ObjectNode request(){return mapper.createObjectNode().put("model","MiniMax-H3-Image").put("prompt","测试");}
    @Test void standardAndEditInputs(){
        assertDoesNotThrow(()->ImageStudioController.validate(request()));
        var edit=request();
        edit.putArray("images").addObject().put("image_url","https://example.org/image.jpg");
        assertDoesNotThrow(()->ImageStudioController.validate(edit));
        edit.put("disable_prompt_enhanced",true);
        assertThrows(IllegalArgumentException.class,()->ImageStudioController.validate(edit));
    }
    @Test void incompatibleSettingsAreRejectedBeforeBilling(){
        for(var body:java.util.List.of(request().put("size","1024x1024").put("area","1K"),
            request().put("disable_prompt_enhanced",true),request().put("aspect_ratio","8:1"),
            request().put("response_format","b64_json").put("stream",true),
            request().put("response_format","b64_json").put("output_format","png").put("n",2),
            request().put("n",11),request().put("api_key","invalid")))
            assertThrows(IllegalArgumentException.class,()->ImageStudioController.validate(body));
    }
}
