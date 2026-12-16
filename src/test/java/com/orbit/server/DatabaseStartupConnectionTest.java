package com.orbit.server;

import static org.assertj.core.api.Assertions.assertThat;

import com.zaxxer.hikari.HikariDataSource;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.sql.Connection;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.mysql.MySQLContainer;

/**
 * 기동 때 첫 DB 연결이 연결 대기 상한(2초)보다 늦어도 기동이 실패하지 않는지 확인한다. (#275)
 *
 * <p>12/14 과부하 때 새 Pod 의 Flyway 가 첫 연결을 2초 안에 맺지 못해 기동에 실패했다. Hikari 는 연결 대기 상한을 드라이버 로그인 타임아웃으로도
 * 넘기므로 첫 연결이 느리면 한 번에 실패한다. 첫 연결만 응답하지 않는 중계기를 앞에 두고, 애플리케이션 설정({@code spring.datasource.hikari})
 * 그대로 만든 풀이 첫 연결을 다시 시도해 결국 연결을 얻는지 본다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class DatabaseStartupConnectionTest {

    @Autowired
    private Environment environment;

    @Test
    @DisplayName("#275: 첫 DB 연결이 연결 대기 상한 안에 맺어지지 않아도 다시 시도해 연결을 얻는다")
    void retriesFirstConnectionOnStartup() throws Exception {
        MySQLContainer mysql = TestcontainersConfiguration.mysql();
        try (StallingFirstConnectionProxy proxy =
                        new StallingFirstConnectionProxy(mysql.getHost(), mysql.getFirstMappedPort());
                HikariDataSource dataSource = dataSourceThrough(proxy, mysql);
                Connection connection = dataSource.getConnection()) {

            assertThat(connection.isValid(1)).isTrue();
            assertThat(proxy.stalledFirstConnection()).isTrue();
        }
    }

    // 운영과 같은 Hikari 설정(대기 상한, 기동 때 재시도 등)을 그대로 쓰고 주소만 중계기로 바꾼다
    private HikariDataSource dataSourceThrough(StallingFirstConnectionProxy proxy, MySQLContainer mysql) {
        HikariDataSource dataSource = new HikariDataSource();
        Binder.get(environment).bind("spring.datasource.hikari", Bindable.ofInstance(dataSource));
        dataSource.setJdbcUrl(mysql.getJdbcUrl()
                .replace(mysql.getHost() + ":" + mysql.getFirstMappedPort(), "127.0.0.1:" + proxy.port()));
        dataSource.setUsername(mysql.getUsername());
        dataSource.setPassword(mysql.getPassword());
        return dataSource;
    }

    /** 첫 연결은 받기만 하고 응답하지 않아 VPN 너머 DB 가 잠깐 늦는 상황을 흉내 내고, 그 뒤 연결은 DB 로 그대로 넘긴다. */
    private static final class StallingFirstConnectionProxy implements AutoCloseable {

        private final ServerSocket server;
        private final String targetHost;
        private final int targetPort;
        private final List<Socket> sockets = new CopyOnWriteArrayList<>();
        private final AtomicBoolean firstStalled = new AtomicBoolean();
        private final Thread acceptor;

        StallingFirstConnectionProxy(String targetHost, int targetPort) throws IOException {
            this.server = new ServerSocket();
            this.server.bind(new InetSocketAddress("127.0.0.1", 0));
            this.targetHost = targetHost;
            this.targetPort = targetPort;
            this.acceptor = Thread.ofVirtual().start(this::acceptLoop);
        }

        int port() {
            return server.getLocalPort();
        }

        boolean stalledFirstConnection() {
            return firstStalled.get();
        }

        // 닫으면 accept 가 예외로 깨어나 끝난다. 닫기 전에 난 예외만 실패로 본다
        private void acceptLoop() {
            try {
                while (true) {
                    Socket client = server.accept();
                    sockets.add(client);
                    if (firstStalled.compareAndSet(false, true)) {
                        continue;
                    }
                    Socket upstream = new Socket(targetHost, targetPort);
                    sockets.add(upstream);
                    Thread.ofVirtual().start(() -> pipe(client, upstream));
                    Thread.ofVirtual().start(() -> pipe(upstream, client));
                }
            } catch (IOException e) {
                if (!server.isClosed()) {
                    throw new UncheckedIOException(e);
                }
            }
        }

        // 테스트가 끝나 소켓을 닫으면 예외로 끝난다. 그 전에 난 예외만 실패로 본다
        private static void pipe(Socket from, Socket to) {
            try (InputStream in = from.getInputStream();
                    OutputStream out = to.getOutputStream()) {
                in.transferTo(out);
            } catch (IOException e) {
                if (!from.isClosed() && !to.isClosed()) {
                    throw new UncheckedIOException(e);
                }
            }
        }

        @Override
        public void close() throws Exception {
            server.close();
            acceptor.join();
            for (Socket socket : sockets) {
                socket.close();
            }
        }
    }
}
