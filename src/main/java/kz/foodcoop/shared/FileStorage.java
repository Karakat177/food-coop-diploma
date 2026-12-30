package kz.foodcoop.shared;

import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.UUID;

/** Files outside the database: social status documents and listing photos. */
public interface FileStorage {
    void put(String key, byte[] content, String contentType);

    byte[] get(String key);

    boolean exists(String key);

    /** Checks the real content (not the file name) and stores the file under a random key. */
    default String save(String folder, MultipartFile file, boolean allowPdf) {
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw ApiException.badRequest("FILE_TYPE");
        }
        String ext = extension(bytes);
        if (ext == null || (ext.equals("pdf") && !allowPdf)) throw ApiException.badRequest("FILE_TYPE");
        String key = folder + "/" + UUID.randomUUID() + "." + ext;
        put(key, bytes, contentType(key));
        return key;
    }

    static String contentType(String key) {
        return key.endsWith(".pdf") ? "application/pdf" : key.endsWith(".png") ? "image/png" : "image/jpeg";
    }

    private static String extension(byte[] b) {
        if (b.length > 4 && b[0] == '%' && b[1] == 'P' && b[2] == 'D' && b[3] == 'F') return "pdf";
        if (b.length > 4 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') return "png";
        if (b.length > 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) return "jpg";
        return null;
    }
}
