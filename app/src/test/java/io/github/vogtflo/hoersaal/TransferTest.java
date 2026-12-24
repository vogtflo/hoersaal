package io.github.vogtflo.hoersaal;

import static org.junit.Assert.*;

import java.io.*;
import java.net.*;
import java.nio.file.Files;
import java.util.Arrays;
import org.junit.*;

public class TransferTest {
    private ServerSocket srv;
    private File dir;
    private final byte[] data = new byte[200_000];
    private String mode = "range";

    private final Transfer.Watch quiet = new Transfer.Watch() {
        public boolean cancelled() { return false; }
        public void progress(long d, long t) {}
    };

    @Before public void up() throws Exception {
        for (int i = 0; i < data.length; i++) data[i] = (byte) (i * 31);
        dir = Files.createTempDirectory("tr").toFile();
        srv = new ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"));
        Thread t = new Thread(() -> {
            try { while (true) serve(srv.accept()); } catch (Exception closed) {}
        });
        t.setDaemon(true);
        t.start();
    }

    // Minimal HTTP/1.1 server: one request per connection.
    private void serve(Socket s) throws Exception {
        try (Socket x = s) {
            BufferedReader in = new BufferedReader(new InputStreamReader(x.getInputStream()));
            String line, range = null;
            while ((line = in.readLine()) != null && !line.isEmpty())
                if (line.toLowerCase().startsWith("range:")) range = line.substring(6).trim();
            long from = range == null ? 0 : Long.parseLong(range.substring(6, range.length() - 1));
            OutputStream out = x.getOutputStream();
            if (mode.equals("404")) { out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n".getBytes()); return; }
            if (mode.equals("cut")) { // announces the full size, sends half, closes
                out.write(("HTTP/1.1 200 OK\r\nContent-Length: " + data.length + "\r\n\r\n").getBytes());
                out.write(data, 0, data.length / 2);
                out.flush();
                return;
            }
            if (from >= data.length) {
                out.write(("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */" + data.length + "\r\nContent-Length: 0\r\n\r\n").getBytes());
                return;
            }
            boolean ranged = range != null && mode.equals("range");
            long start = ranged ? from : 0;
            out.write(((ranged ? "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes " + from + "-" + (data.length - 1) + "/" + data.length + "\r\n"
                : "HTTP/1.1 200 OK\r\n") + "Content-Length: " + (data.length - start) + "\r\n\r\n").getBytes());
            out.write(data, (int) start, (int) (data.length - start));
            out.flush();
        }
    }

    @After public void down() throws Exception { srv.close(); }

    private String url() { return "http://127.0.0.1:" + srv.getLocalPort() + "/f"; }

    private void check(File f) throws Exception { assertArrayEquals(data, Files.readAllBytes(f.toPath())); }

    @Test public void fullDownload() throws Exception {
        File part = new File(dir, "a.part"), mp4 = new File(dir, "a.mp4");
        assertTrue(Transfer.run(url(), part, mp4, quiet));
        check(mp4);
        assertFalse(part.exists());
    }

    @Test public void resumesFromPartFile() throws Exception {
        File part = new File(dir, "b.part"), mp4 = new File(dir, "b.mp4");
        Files.write(part.toPath(), Arrays.copyOf(data, 70_000));
        assertTrue(Transfer.run(url(), part, mp4, quiet));
        check(mp4);
    }

    @Test public void serverIgnoringRangeRestartsFromZero() throws Exception {
        mode = "norange";
        File part = new File(dir, "c.part"), mp4 = new File(dir, "c.mp4");
        Files.write(part.toPath(), Arrays.copyOf(data, 70_000));
        assertTrue(Transfer.run(url(), part, mp4, quiet));
        check(mp4); // not 270 000 bytes with the start twice
    }

    @Test public void completePartIsRenamedOn416() throws Exception {
        File part = new File(dir, "d.part"), mp4 = new File(dir, "d.mp4");
        Files.write(part.toPath(), data);
        assertTrue(Transfer.run(url(), part, mp4, quiet));
        check(mp4);
    }

    @Test public void oversizedPartIsDroppedOn416() throws Exception {
        File part = new File(dir, "e.part"), mp4 = new File(dir, "e.mp4");
        Files.write(part.toPath(), Arrays.copyOf(data, data.length + 10));
        try { Transfer.run(url(), part, mp4, quiet); fail(); } catch (IOException expected) {}
        assertFalse(part.exists());
        assertFalse(mp4.exists());
    }

    @Test public void cutOffTransferKeepsPartAndThrows() throws Exception {
        mode = "cut";
        File part = new File(dir, "f.part"), mp4 = new File(dir, "f.mp4");
        try { Transfer.run(url(), part, mp4, quiet); fail(); } catch (IOException expected) {}
        assertFalse(mp4.exists());
        assertTrue(part.exists()); // next try resumes from here
    }

    @Test public void http404IsAStopNotARetry() throws Exception {
        mode = "404";
        try { Transfer.run(url(), new File(dir, "g.part"), new File(dir, "g.mp4"), quiet); fail(); }
        catch (Transfer.Stop expected) {}
    }
}
