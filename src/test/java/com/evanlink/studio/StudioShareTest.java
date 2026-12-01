package com.evanlink.studio;

import java.nio.file.Files;
import java.nio.file.attribute.FileTime;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class StudioShareTest {
    @Test void linkServesSamePixelsAndExpires() throws Exception {
        var service=new StudioShareController();
        try {
            var request=new MockHttpServletRequest();
            request.addHeader("X-Studio-Request","1");
            var bytes=new java.io.ByteArrayOutputStream();
            javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(2,2,1),"png",bytes);
            request.setContent(bytes.toByteArray());
            String path=service.share(request).get("url");
            String id=path.substring(path.lastIndexOf('/')+1);
            var file=service.view(id).getBody().getFile().toPath();
            try {
                assertArrayEquals(bytes.toByteArray(),Files.readAllBytes(file));
                Files.setLastModifiedTime(file,FileTime.fromMillis(0));
                assertEquals(404,assertThrows(ResponseStatusException.class,()->service.view(id)).getStatusCode().value());
            } finally {Files.deleteIfExists(file);}
        } finally {service.close();}
    }
}
