package com.evanlink.studio;

import jakarta.annotation.PreDestroy;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;

@RestController
@RequestMapping("/api/image-studio/shares")
public class StudioShareController {
    private static final int LIMIT = 12 * 1024 * 1024;
    private static final long TTL = Duration.ofHours(24).toMillis();
    private final Path root = Path.of(System.getProperty("java.io.tmpdir"), "evan-studio-shares");
    private final ScheduledExecutorService cleaner = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread thread = new Thread(r, "studio-share-cleanup");
        thread.setDaemon(true);
        return thread;
    });

    public StudioShareController() {
        cleaner.scheduleWithFixedDelay(() -> {
            try { usedSpace(); } catch (IOException ignored) { /* Retry on the next sweep. */ }
        }, 0, 10, TimeUnit.MINUTES);
    }

    @PreDestroy public void close() { cleaner.shutdownNow(); }

    private synchronized long usedSpace() throws IOException {
        if (!Files.isDirectory(root)) return 0;
        long total = 0;
        try (var files = Files.newDirectoryStream(root)) {
            for (Path file : files) {
                if (expired(file)) Files.deleteIfExists(file);
                else total += Files.size(file);
            }
        }
        return total;
    }

    private boolean expired(Path file) throws IOException {
        return System.currentTimeMillis() - Files.getLastModifiedTime(file).toMillis() >= TTL;
    }

    @PostMapping(consumes="application/octet-stream")
    public synchronized Map<String,String> share(HttpServletRequest req) throws IOException {
        if (!"1".equals(req.getHeader("X-Studio-Request")) || "cross-site".equals(req.getHeader("Sec-Fetch-Site")))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if (req.getContentLengthLong() > LIMIT) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
        byte[] data = req.getInputStream().readNBytes(LIMIT + 1);
        if (data.length > LIMIT) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
        String ext;
        if (data.length >= 8 && Arrays.equals(Arrays.copyOf(data,8),new byte[]{(byte)137,80,78,71,13,10,26,10})) ext="png";
        else if (data.length>=3 && data[0]==(byte)255 && data[1]==(byte)216 && data[2]==(byte)255) ext="jpeg";
        else if (data.length>=12 && new String(data,0,4,java.nio.charset.StandardCharsets.US_ASCII).equals("RIFF") && new String(data,8,4,java.nio.charset.StandardCharsets.US_ASCII).equals("WEBP")) ext="webp";
        else throw new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE);
        Files.createDirectories(root);
        if (usedSpace()+data.length > 128L*1024*1024) throw new ResponseStatusException(HttpStatus.INSUFFICIENT_STORAGE);
        String id = UUID.randomUUID()+"."+ext;
        Path file=root.resolve(id);
        try { Files.write(file,data,StandardOpenOption.CREATE_NEW); }
        catch(IOException failure){Files.deleteIfExists(file);throw failure;}
        return Map.of("url","/api/image-studio/shares/"+id);
    }

    @GetMapping("/{id}")
    public ResponseEntity<FileSystemResource> view(@PathVariable String id) throws IOException {
        if (!id.matches("[a-f0-9-]{36}\\.(jpeg|png|webp)")) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        Path file = root.resolve(id);
        if (!Files.isRegularFile(file) || expired(file)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
            .header("X-Content-Type-Options","nosniff").header("Content-Security-Policy","sandbox; default-src 'none'")
            .header("Referrer-Policy","no-referrer")
            .contentType(MediaType.parseMediaType("image/"+id.substring(id.lastIndexOf('.')+1)))
            .body(new FileSystemResource(file));
    }
}
