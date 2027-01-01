package com.urbanpulse.backend.incidents.storage;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

class TcpFaultProxyTest {

    private static final int BATCHES = 20;
    private static final int PROXIES_PER_BATCH = 100;
    /** Para que los hilos del lote ya esten bloqueados en accept(): si no han llegado, el fallo no aparece. */
    private static final int SETTLE_MILLIS = 50;
    /** De sobra para una conexion local. */
    private static final int CONNECT_TIMEOUT_MILLIS = 50;

    /**
     * Con el proxy recien cerrado entraba a veces una conexion, y el almacen "parado" respondia (#436). Depende
     * del momento, por eso son muchos cierres. Se reproduce en Linux; en Windows, no.
     */
    @Test
    @Tag("regression")
    void close_connectingRightAfter_isAlwaysRefused() throws InterruptedException {
        int connected = 0;
        for (int batch = 0; batch < BATCHES; batch++) {
            // given: proxies esperando conexiones. El destino da igual: no llega a usarse
            List<TcpFaultProxy> proxies = Stream.generate(() -> new TcpFaultProxy("127.0.0.1", 1))
                    .limit(PROXIES_PER_BATCH).toList();
            Thread.sleep(SETTLE_MILLIS);

            // when
            for (TcpFaultProxy proxy : proxies) {
                proxy.close();
                if (connects(URI.create(proxy.endpoint()).getPort())) {
                    connected++;
                }
            }
        }

        // then
        assertThat(connected).as("conexiones aceptadas tras cerrar, de %d", BATCHES * PROXIES_PER_BATCH).isZero();
    }

    private static boolean connects(int port) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", port), CONNECT_TIMEOUT_MILLIS);
            return true;
        } catch (IOException e) {
            return false;
        }
    }
}
