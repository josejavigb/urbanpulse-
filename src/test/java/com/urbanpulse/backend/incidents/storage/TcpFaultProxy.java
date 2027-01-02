package com.urbanpulse.backend.incidents.storage;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/** Proxy TCP minimo entre el adaptador y el almacen, para provocar fallos de red de verdad. */
public final class TcpFaultProxy implements AutoCloseable {

    public enum Mode {
        /** Reenvia en los dos sentidos. */
        FORWARD,
        /** Acepta la conexion y no responde nunca. */
        HANG,
        /** Reenvia la peticion y corta cuando llega la respuesta, sin devolverla: el almacen ya ha hecho el trabajo. */
        CUT_RESPONSE,
        /** No escucha: las conexiones se rechazan, como con el almacen parado. */
        REFUSE
    }

    private final String upstreamHost;
    private final int upstreamPort;
    private final int port;
    private final Set<Socket> open = ConcurrentHashMap.newKeySet();
    private final AtomicInteger accepted = new AtomicInteger();
    private volatile Mode mode = Mode.FORWARD;
    private ServerSocket server;
    private Thread acceptor;

    public TcpFaultProxy(String upstreamHost, int upstreamPort) {
        this.upstreamHost = upstreamHost;
        this.upstreamPort = upstreamPort;
        this.server = listen(0);
        this.port = server.getLocalPort();
    }

    public String endpoint() {
        return "http://127.0.0.1:" + port;
    }

    /**
     * Cambia el modo y corta las conexiones abiertas, para que las guardadas por el cliente no sigan en el anterior.
     *
     * @return si ha cortado alguna
     */
    public synchronized boolean mode(Mode newMode) {
        mode = newMode;
        if (newMode == Mode.REFUSE) {
            closeQuietly(server);
            awaitAcceptor();
        } else if (server.isClosed()) {
            server = listen(port);
        }
        boolean anyOpen = !open.isEmpty();
        cutAll();
        return anyOpen;
    }

    /** Conexiones aceptadas desde que se creo. */
    public int acceptedConnections() {
        return accepted.get();
    }

    /** Deja de escuchar: las conexiones nuevas se rechazan. */
    @Override
    public void close() {
        mode(Mode.REFUSE);
    }

    private ServerSocket listen(int onPort) {
        try {
            ServerSocket socket = new ServerSocket();
            socket.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), onPort), 200);
            acceptor = daemon(() -> accept(socket));
            return socket;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Con el socket cerrado, el sistema aun puede aceptar una conexion hasta que el hilo sale de accept(). */
    private void awaitAcceptor() {
        try {
            acceptor.join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void accept(ServerSocket socket) {
        while (!socket.isClosed()) {
            try {
                Socket client = socket.accept();
                accepted.incrementAndGet();
                open.add(client);
                Mode current = mode;
                if (current != Mode.HANG) {
                    Socket upstream = new Socket(upstreamHost, upstreamPort);
                    open.add(upstream);
                    daemon(() -> pump(client, upstream, false));
                    daemon(() -> pump(upstream, client, current == Mode.CUT_RESPONSE));
                }
            } catch (IOException e) {
                // cerrado, o el almacen no acepta: la siguiente vuelta lo decide
            }
        }
    }

    private void pump(Socket from, Socket to, boolean cutFinalResponse) {
        byte[] buffer = new byte[16 * 1024];
        try (from; to) {
            InputStream in = from.getInputStream();
            OutputStream out = to.getOutputStream();
            for (int read = in.read(buffer); read != -1; read = in.read(buffer)) {
                // El 100 Continue no es la respuesta: sin el, el cliente no enviaria el cuerpo
                if (cutFinalResponse && !startsWith(buffer, read, "HTTP/1.1 100")) {
                    return;
                }
                out.write(buffer, 0, read);
                out.flush();
            }
        } catch (IOException e) {
            // conexion cortada: es lo que se prueba
        } finally {
            open.remove(from);
            open.remove(to);
        }
    }

    private static boolean startsWith(byte[] buffer, int length, String prefix) {
        return new String(buffer, 0, Math.min(length, prefix.length()), StandardCharsets.US_ASCII).equals(prefix);
    }

    private void cutAll() {
        open.forEach(TcpFaultProxy::closeQuietly);
        open.clear();
    }

    private static void closeQuietly(AutoCloseable closeable) {
        try {
            closeable.close();
        } catch (Exception ignored) {
            // ya estaba cerrado
        }
    }

    private static Thread daemon(Runnable task) {
        Thread thread = new Thread(task, "tcp-fault-proxy");
        thread.setDaemon(true);
        thread.start();
        return thread;
    }
}
