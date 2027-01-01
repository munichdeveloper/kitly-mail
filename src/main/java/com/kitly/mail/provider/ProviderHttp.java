package com.kitly.mail.provider;

import io.netty.channel.ChannelOption;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import reactor.netty.http.client.HttpClient;
import reactor.netty.resources.ConnectionProvider;

import java.time.Duration;

/** HTTP connector for mail providers that never sends a request twice on its own. */
public final class ProviderHttp {

    private static final Duration MAX_CONNECT_TIMEOUT = Duration.ofSeconds(10);

    private ProviderHttp() {
    }

    /**
     * Uses a new connection per email and no automatic retry, so a request is transmitted at most once.
     * Connecting times out before the whole call does, so "not connected" stays distinguishable from "no answer".
     */
    public static ReactorClientHttpConnector connector(Duration timeout) {
        Duration half = timeout.dividedBy(2);
        Duration connect = half.compareTo(MAX_CONNECT_TIMEOUT) < 0 ? half : MAX_CONNECT_TIMEOUT;
        return new ReactorClientHttpConnector(HttpClient.create(ConnectionProvider.newConnection())
                .disableRetry(true)
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, (int) Math.max(1, connect.toMillis())));
    }
}
