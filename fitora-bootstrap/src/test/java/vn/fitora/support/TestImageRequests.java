package vn.fitora.support;

import java.net.URI;
import java.net.http.HttpRequest;
import java.time.Duration;
import java.util.UUID;

public final class TestImageRequests {
    private TestImageRequests() { }

    public static byte[] png() {
        return new byte[] { (byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 0 };
    }

    public static HttpRequest upload(int port, String token, UUID session, UUID requestId, byte[] image) {
        String boundary = "fitora-test-boundary";
        String fields = "";
        if (session != null) fields += field(boundary, "sessionId", session.toString());
        if (requestId != null) fields += field(boundary, "requestId", requestId.toString());
        String imageHeader = "--" + boundary + "\r\nContent-Disposition: form-data; name=\"image\"; filename=\"a.png\"\r\n"
                + "Content-Type: image/png\r\n\r\n";
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/chat/image"))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .timeout(Duration.ofSeconds(30))
                .POST(HttpRequest.BodyPublishers.concat(HttpRequest.BodyPublishers.ofString(fields + imageHeader),
                        HttpRequest.BodyPublishers.ofByteArray(image),
                        HttpRequest.BodyPublishers.ofString("\r\n--" + boundary + "--\r\n")))
                .build();
    }

    private static String field(String boundary, String name, String value) {
        return "--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + name + "\"\r\n\r\n" + value + "\r\n";
    }
}
