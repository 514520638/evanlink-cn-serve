package com.evanlink.studio;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.server.ResponseStatusException;
import com.evanlink.service.AdminAuthService;
import static org.junit.jupiter.api.Assertions.*;

class StudioImageFetchTest {
    @Test void anonymousCannotUseServerDownloader() {
        var controller=new StudioImageFetchController(new AdminAuthService());
        var failure=assertThrows(ResponseStatusException.class,()->controller.fetch(new StudioImageFetchController.Source("https://example.org"),new MockHttpServletRequest()));
        assertEquals(401,failure.getStatusCode().value());
    }
    @Test void detectsJpegWithoutRelyingOnCdnContentType() {
        assertEquals("image/jpeg",StudioImageFetchController.detectType(new byte[]{(byte)255,(byte)216,(byte)255,0}));
        assertThrows(ResponseStatusException.class,()->StudioImageFetchController.detectType("<html>Expired</html>".getBytes()));
    }
    @Test void blocksInternalAndUnrelatedHosts() {
        for(String url:java.util.List.of("http://127.0.0.1/","https://localhost/","https://example.org/","https://minimax.chat.evil.example/","https://user:pass@minimax.chat/","https://minimax.chat:8080/"))
            assertThrows(Exception.class,()->StudioImageFetchController.validate(url));
    }
}
