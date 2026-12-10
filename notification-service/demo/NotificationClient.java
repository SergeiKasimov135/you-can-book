import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;

/** Run with: YCB_TOKEN=<access token> java demo/NotificationClient.java */
public class NotificationClient {
    public static void main(String[] args) throws InterruptedException {
        String token = System.getenv("YCB_TOKEN");
        if (token == null || token.isBlank()) {
            System.err.println("Set YCB_TOKEN to the JWT returned by POST /api/auth/login");
            System.exit(2);
        }
        String url = System.getenv().getOrDefault("YCB_WS_URL", "ws://localhost:8081/ws/notifications");
        CountDownLatch closed = new CountDownLatch(1);
        WebSocket socket = HttpClient.newHttpClient().newWebSocketBuilder()
                .buildAsync(URI.create(url), new WebSocket.Listener() {
                    private final StringBuilder buffer = new StringBuilder();

                    @Override
                    public void onOpen(WebSocket webSocket) {
                        System.out.println("Connected to " + url);
                        webSocket.request(1);
                    }

                    @Override
                    public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
                        buffer.append(data);
                        if (last) {
                            System.out.println(buffer);
                            buffer.setLength(0);
                        }
                        webSocket.request(1);
                        return null;
                    }

                    @Override
                    public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
                        System.out.println("WebSocket closed: " + statusCode + " " + reason);
                        closed.countDown();
                        return null;
                    }

                    @Override
                    public void onError(WebSocket webSocket, Throwable error) {
                        System.err.println("WebSocket error: " + error.getMessage());
                        closed.countDown();
                    }
                }).join();
        socket.sendText("{\"type\":\"AUTH\",\"token\":\"" + token + "\"}", true).join();
        closed.await();
    }
}
