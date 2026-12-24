package io.github.vogtflo.hoersaal;

import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;

// One resumable HTTP download into a .part file; renamed to the final file only when complete.
class Transfer {
    // Retrying cannot help (HTTP 4xx, no space): the caller waits for a manual tap.
    static class Stop extends IOException { Stop(String m) { super(m); } }

    interface Watch {
        boolean cancelled();
        void progress(long done, long total);
    }

    // Returns true when the file is complete, false when cancelled. Other failures throw (IOException = retry).
    static boolean run(String url, File part, File done, Watch w) throws IOException, InterruptedException {
        long have = part.length();
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        if (have > 0) c.setRequestProperty("Range", "bytes=" + have + "-");
        int code = c.getResponseCode();
        if (code == 416) { // range past the end: complete only if the server size matches the .part file
            String cr = c.getHeaderField("Content-Range");
            if (cr != null && cr.endsWith("/" + have)) return part.renameTo(done);
            part.delete();
            throw new IOException("bad range");
        }
        if (code >= 400 && code < 500 && code != 408 && code != 429) throw new Stop("HTTP " + code);
        if (code != 200 && code != 206) throw new IOException("HTTP " + code);
        if (code == 200) have = 0; // server ignored Range
        long len = c.getContentLengthLong();
        long total = len < 0 ? 0 : have + len;
        if (total > 0 && part.getParentFile().getUsableSpace() < total - have + (50L << 20)) throw new Stop("Not enough free space");
        w.progress(have, total);
        long n0 = have;
        try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(part, have > 0)) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                if (w.cancelled()) return false;
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                out.write(buf, 0, n);
                n0 += n;
                w.progress(n0, total);
            }
        }
        if (total > 0 && n0 < total) throw new IOException("connection closed early"); // retry, never keep a cut-off file
        return part.renameTo(done);
    }
}
