import com.sun.net.httpserver.HttpServer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/*
 * OME 송출 허가 웹훅을 대신 받는 임시 서버(로컬 확인용). 서비스 코드가 아니다.
 * 실행: 저장소 루트에서 java tools/ome-check/Webhook.java
 * 모드 바꾸기: http://localhost:9595/mode?allow (허가), ?deny (거절), ?hang (응답하지 않음)
 */
static volatile String mode = "allow";

void main() throws Exception {
    byte[] secret = readSecret().getBytes(StandardCharsets.UTF_8);
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 9595), 0);
    server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());

    server.createContext("/mode", exchange -> {
        String next = String.valueOf(exchange.getRequestURI().getQuery());
        if (List.of("allow", "deny", "hang").contains(next)) mode = next;
        reply(exchange, 200, "mode=" + mode);
    });

    server.createContext("/", exchange -> {
        byte[] body = exchange.getRequestBody().readAllBytes();
        // 서명은 JSON으로 바꾸기 전의 원문으로 확인한다.
        if (!isSigned(secret, body, exchange.getRequestHeaders().getFirst("X-OME-Signature"))) {
            log("서명 불일치: .env의 OME_WEBHOOK_SECRET이 OME를 켤 때와 같은지 확인한다");
            reply(exchange, 401, "{}");
            return;
        }
        String json = new String(body, StandardCharsets.UTF_8);
        String status = field(json, "status");
        String applied = mode;
        log(status + " " + (status.equals("opening") ? applied + " " : "") + field(json, "url").replaceAll("\\?.*", ""));
        if (!status.equals("opening")) {
            reply(exchange, 200, "{}");
            return;
        }
        if (applied.equals("hang")) {
            sleepQuietly(30_000);
        }
        reply(exchange, 200, "{\"allowed\": " + applied.equals("allow") + ", \"reason\": \"" + applied + "\"}");
    });
    server.start();
    log("웹훅 대기 중 (127.0.0.1:9595)");
}

String readSecret() throws IOException {
    String value = System.getenv("OME_WEBHOOK_SECRET");
    if (value == null && Files.exists(Path.of(".env"))) {
        value = Files.readAllLines(Path.of(".env")).stream()
                .filter(line -> line.startsWith("OME_WEBHOOK_SECRET="))
                .map(line -> line.substring(line.indexOf('=') + 1).strip())
                .findFirst().orElse(null);
    }
    if (value == null || value.isEmpty()) {
        throw new IllegalStateException(".env에 OME_WEBHOOK_SECRET을 채우고 저장소 루트에서 실행한다.");
    }
    return value;
}

static boolean isSigned(byte[] secret, byte[] body, String signature) {
    try {
        Mac mac = Mac.getInstance("HmacSHA1");
        mac.init(new SecretKeySpec(secret, "HmacSHA1"));
        String expected = Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal(body));
        String actual = String.valueOf(signature).replaceAll("=+$", "");
        return MessageDigest.isEqual(expected.getBytes(), actual.getBytes());
    } catch (java.security.GeneralSecurityException e) {
        throw new IllegalStateException(e);
    }
}

static String field(String json, String name) {
    var matcher = Pattern.compile("\"" + name + "\"\\s*:\\s*\"([^\"]*)\"").matcher(json);
    return matcher.find() ? matcher.group(1).replace("\\/", "/") : "-";
}

static void reply(com.sun.net.httpserver.HttpExchange exchange, int status, String text) throws IOException {
    byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
    exchange.sendResponseHeaders(status, bytes.length);
    try (var out = exchange.getResponseBody()) {
        out.write(bytes);
    }
}

static void sleepQuietly(long millis) {
    try {
        Thread.sleep(millis);
    } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
    }
}

static void log(String message) {
    IO.println(java.time.Instant.now() + " " + message);
}
