package br.com.tasystorage.tasy;

import static br.com.tasystorage.exception.Failure.*;

import br.com.tasystorage.config.TasySettings;
import br.com.tasystorage.exception.Failure;
import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.Flow.Subscription;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class TasyHttp implements AutoCloseable {
    private static final Logger LOG = LoggerFactory.getLogger(TasyHttp.class);
    private final HttpClient client;
    private final String base;
    private final int timeout;
    private final boolean enabled;

    public TasyHttp(TasySettings settings, @Value("${tasy.enabled:true}") boolean enabled) {
        this.enabled = enabled;
        base = settings.baseUrl().toString().replaceFirst("/+$", "");
        timeout = settings.timeoutSeconds();
        client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(Math.min(timeout, 10)))
                .followRedirects(HttpClient.Redirect.NEVER).version(HttpClient.Version.HTTP_1_1).build();
    }

    public boolean enabled() {
        return enabled;
    }

    public HttpRequest.Builder request(String path) {
        if (!enabled) throw SERVICE_UNAVAILABLE.error();
        return HttpRequest.newBuilder(URI.create(base + path)).timeout(Duration.ofSeconds(timeout));
    }

    public HttpRequest.Builder withOrigin(String path) {
        String origin = base.replaceFirst("/TasyAppServer$", "");
        return request(path).header("Origin", origin).header("Referer", origin + "/")
                .header("Accept", "application/json, text/plain, */*").header("User-Agent", "Tasy Storage API/1.0");
    }

    public HttpResponse<byte[]> send(HttpRequest request, Failure onError) {
        var pending = client.sendAsync(request, info -> new LimitedBody());
        try {
            var response = pending.get(timeout, TimeUnit.SECONDS);
            if (response.statusCode() == 503 || response.statusCode() == 429) {
                LOG.warn("Tasy upstream returned HTTP {} for {}{}", response.statusCode(),
                        request.uri().getHost(), request.uri().getRawPath());
                throw SERVICE_UNAVAILABLE.error();
            }
            if (response.statusCode() == 504 || response.statusCode() == 408) throw TASY_TIMEOUT.error();
            return response;
        } catch (TimeoutException e) {
            pending.cancel(true);
            LOG.warn("Tasy request timed out for {}{}", request.uri().getHost(), request.uri().getRawPath());
            throw TASY_TIMEOUT.error();
        } catch (InterruptedException e) {
            pending.cancel(true);
            Thread.currentThread().interrupt();
            throw SERVICE_UNAVAILABLE.error();
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            LOG.warn("Tasy request failed before receiving an HTTP response for {}{} ({})",
                    request.uri().getHost(), request.uri().getRawPath(),
                    cause == null ? "unknown" : cause.getClass().getSimpleName());
            if (e.getCause() instanceof HttpTimeoutException) throw TASY_TIMEOUT.error();
            throw onError.error();
        }
    }

    @Override
    public void close() {
        client.shutdownNow();
    }

    // Tokens e localizações são pequenos. Não acumule páginas de erro ou respostas ilimitadas.
    private static final class LimitedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final HttpResponse.BodySubscriber<byte[]> delegate = HttpResponse.BodySubscribers.ofByteArray();
        private Subscription subscription;
        private long remaining = 256 * 1024;

        public CompletionStage<byte[]> getBody() { return delegate.getBody(); }
        public void onSubscribe(Subscription subscription) {
            this.subscription = subscription;
            delegate.onSubscribe(subscription);
        }
        public void onNext(List<ByteBuffer> chunks) {
            for (ByteBuffer chunk : chunks) {
                remaining -= chunk.remaining();
                if (remaining < 0) {
                    subscription.cancel();
                    onError(new IOException("Resposta do Tasy acima do limite"));
                    return;
                }
            }
            delegate.onNext(chunks);
        }
        public void onError(Throwable error) { delegate.onError(error); }
        public void onComplete() { delegate.onComplete(); }
    }
}
