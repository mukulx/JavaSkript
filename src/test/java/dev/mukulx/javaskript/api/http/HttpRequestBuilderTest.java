package dev.mukulx.javaskript.api.http;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mockStatic;

import dev.mukulx.javaskript.TestPlugin;
import dev.mukulx.javaskript.util.ServerUtil;
import java.net.ConnectException;
import java.net.http.HttpClient;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HttpRequestBuilderTest {

  // Nothing listens on port 1, so the connection is refused straight away
  private static final String UNREACHABLE = "http://127.0.0.1:1/";
  private final HttpClient client = HttpClient.newHttpClient();

  @Test
  void failedRequestFailsTheFuture() {
    CompletableFuture<?> future = new HttpRequestBuilder(client, UNREACHABLE).sendAsync();

    ExecutionException error =
        assertThrows(ExecutionException.class, () -> future.get(5, TimeUnit.SECONDS));
    assertInstanceOf(ConnectException.class, HttpHelper.unwrap(error));
  }

  @Test
  void failedRequestReachesTheFailureCallback() throws Exception {
    CompletableFuture<Throwable> failure = new CompletableFuture<>();

    new HttpRequestBuilder(client, UNREACHABLE).sendGlobal(response -> {}, failure::complete);

    assertInstanceOf(ConnectException.class, failure.get(5, TimeUnit.SECONDS));
  }

  @Test
  void callbackQueuedBeforeUnloadIsNotRunAfterClose(@TempDir Path temp) {
    var plugin = TestPlugin.create(temp.toFile());
    var owner = new HttpHelper(plugin, client, "Example.java");
    var queued = new AtomicReference<Runnable>();
    var calls = new AtomicInteger();
    try (var server = mockStatic(ServerUtil.class)) {
      server
          .when(() -> ServerUtil.runSync(eq(plugin), any(Runnable.class)))
          .thenAnswer(
              invocation -> {
                queued.set(invocation.getArgument(1));
                return null;
              });
      owner.deliver(calls::incrementAndGet);
      queued.get().run();
      assertEquals(1, calls.get());

      owner.deliver(calls::incrementAndGet);
      owner.close();
      queued.get().run();
      assertEquals(1, calls.get());
    }
  }
}
