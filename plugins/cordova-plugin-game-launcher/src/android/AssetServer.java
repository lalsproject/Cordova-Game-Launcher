package com.lalskomputer.gamehub;

import android.content.res.AssetManager;
import android.util.Log;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Server HTTP minimalis yang jalan di 127.0.0.1, menyajikan file dari folder
 * "www" (assets Cordova) ke WebView lewat http://, bukan file://.
 *
 * Kenapa perlu: skema file:// punya banyak batasan (CORS, XHR/fetch lokal,
 * Service Worker, dsb) yang sering bikin game-game export (Construct, dsb)
 * gagal jalan. Dengan http://127.0.0.1 semua itu berfungsi normal seperti di
 * browser desktop.
 *
 * FITUR UTAMA (perbaikan bug game "error"):
 *  1. Case-insensitive asset lookup: kalau game minta "TouchSheet.css" tapi
 *     file sebenarnya "touchsheet.css" (atau sebaliknya), tetap ditemukan.
 *     Ini umum terjadi karena developer game testing di Windows/Mac yang
 *     filesystem-nya tidak case-sensitive, lalu APK Android (yang
 *     case-sensitive) jadi gagal memuat asset tsb.
 *  2. Fallback lewat header Referer: sebagian game export men-generate path
 *     absolut ("/something.png") yang sebenarnya dimaksudkan relatif
 *     terhadap folder game itu sendiri. Kalau path persis tidak ketemu di
 *     root, server mencoba lagi relatif terhadap folder game yang sedang
 *     memanggil (diambil dari header Referer).
 */
public class AssetServer extends Thread {

    private static final String TAG = "AssetServer";

    private final AssetManager assets;
    private final String assetRoot; // contoh: "www"
    private final ServerSocket serverSocket;
    private volatile boolean running = true;

    public AssetServer(AssetManager assets, String assetRoot) throws IOException {
        this.assets = assets;
        this.assetRoot = assetRoot;
        // port 0 = diberi port bebas oleh sistem, dibind langsung di constructor
        // supaya begitu objek ini selesai dibuat, getPort() sudah valid.
        this.serverSocket = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
    }

    public int getPort() {
        return serverSocket.getLocalPort();
    }

    @Override
    public void run() {
        while (running) {
            try {
                final Socket client = serverSocket.accept();
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        handleClient(client);
                    }
                }).start();
            } catch (IOException e) {
                if (running) {
                    Log.w(TAG, "accept() error: " + e.getMessage());
                }
            }
        }
    }

    public void stopServer() {
        running = false;
        try {
            serverSocket.close();
        } catch (IOException ignored) {
        }
    }

    private void handleClient(Socket client) {
        try {
            BufferedReader in = new BufferedReader(new InputStreamReader(client.getInputStream(), "UTF-8"));
            String requestLine = in.readLine();
            if (requestLine == null) {
                client.close();
                return;
            }

            Map<String, String> headers = new HashMap<String, String>();
            String line;
            while ((line = in.readLine()) != null && line.length() > 0) {
                int idx = line.indexOf(':');
                if (idx > 0) {
                    headers.put(line.substring(0, idx).trim().toLowerCase(Locale.ROOT), line.substring(idx + 1).trim());
                }
            }

            String[] parts = requestLine.split(" ");
            if (parts.length < 2) {
                client.close();
                return;
            }

            String rawPath = parts[1].split("\\?")[0];
            String requestPath = URLDecoder.decode(rawPath, "UTF-8");
            if (requestPath.equals("/")) {
                requestPath = "/index.html";
            }

            String assetPath = normalize(assetRoot + requestPath);

            InputStream is = openCaseInsensitive(assetPath);

            // Fallback: path absolut yang sebenarnya relatif terhadap folder game
            if (is == null) {
                String referer = headers.get("referer");
                if (referer != null) {
                    String refererDir = refererToAssetDir(referer);
                    if (refererDir != null) {
                        String fileName = requestPath.substring(requestPath.lastIndexOf('/') + 1);
                        String candidate = normalize(refererDir + "/" + fileName);
                        is = openCaseInsensitive(candidate);
                        if (is != null) {
                            Log.w(TAG, "Resolved via Referer fallback: " + requestPath + " -> " + candidate);
                            assetPath = candidate;
                        }
                    }
                }
            }

            OutputStream out = client.getOutputStream();

            if (is == null) {
                Log.w(TAG, "404 Not Found: " + assetPath);
                byte[] body = ("404 Not Found: " + requestPath).getBytes("UTF-8");
                writeResponse(out, "404 Not Found", "text/plain; charset=utf-8", body);
                client.close();
                return;
            }

            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] tmp = new byte[8192];
            int n;
            while ((n = is.read(tmp)) != -1) {
                buffer.write(tmp, 0, n);
            }
            is.close();

            writeResponse(out, "200 OK", guessMime(assetPath), buffer.toByteArray());
            client.close();
        } catch (Exception e) {
            Log.e(TAG, "handleClient error: " + e.getMessage());
            try {
                client.close();
            } catch (IOException ignored) {
            }
        }
    }

    private void writeResponse(OutputStream out, String status, String mime, byte[] data) throws IOException {
        StringBuilder header = new StringBuilder();
        header.append("HTTP/1.1 ").append(status).append("\r\n");
        header.append("Content-Type: ").append(mime).append("\r\n");
        header.append("Content-Length: ").append(data.length).append("\r\n");
        header.append("Access-Control-Allow-Origin: *\r\n");
        header.append("Cache-Control: no-cache\r\n");
        header.append("Connection: close\r\n\r\n");
        out.write(header.toString().getBytes("UTF-8"));
        out.write(data);
        out.flush();
    }

    /**
     * Mencoba buka asset persis sesuai path; kalau gagal, cari lagi folder per
     * folder dengan toleransi huruf besar/kecil.
     */
    private InputStream openCaseInsensitive(String path) {
        try {
            return assets.open(path);
        } catch (IOException ignored) {
            // lanjut ke pencarian case-insensitive di bawah
        }
        try {
            String[] segments = path.split("/");
            String current = "";
            for (String seg : segments) {
                if (seg.isEmpty()) continue;
                String[] listing = assets.list(current);
                if (listing == null) return null;
                String match = null;
                for (String entry : listing) {
                    if (entry.equals(seg)) { match = entry; break; }
                }
                if (match == null) {
                    for (String entry : listing) {
                        if (entry.equalsIgnoreCase(seg)) { match = entry; break; }
                    }
                }
                if (match == null) return null;
                current = current.isEmpty() ? match : current + "/" + match;
            }
            return assets.open(current);
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * Ubah URL Referer (http://127.0.0.1:PORT/www/games/foo/index.html) jadi
     * path folder relatif terhadap assetRoot (www/games/foo).
     */
    private String refererToAssetDir(String referer) {
        try {
            int schemeIdx = referer.indexOf("://");
            if (schemeIdx < 0) return null;
            int pathIdx = referer.indexOf('/', schemeIdx + 3);
            if (pathIdx < 0) return null;
            String path = referer.substring(pathIdx);
            String assetPath = normalize(assetRoot + path);
            int lastSlash = assetPath.lastIndexOf('/');
            return lastSlash >= 0 ? assetPath.substring(0, lastSlash) : null;
        } catch (Exception e) {
            return null;
        }
    }

    private String normalize(String path) {
        String p = path.replaceAll("/+", "/");
        if (p.startsWith("/")) p = p.substring(1);
        return p;
    }

    private String guessMime(String path) {
        String p = path.toLowerCase(Locale.ROOT);
        if (p.endsWith(".html") || p.endsWith(".htm")) return "text/html; charset=utf-8";
        if (p.endsWith(".js")) return "application/javascript; charset=utf-8";
        if (p.endsWith(".css")) return "text/css; charset=utf-8";
        if (p.endsWith(".json")) return "application/json; charset=utf-8";
        if (p.endsWith(".png")) return "image/png";
        if (p.endsWith(".jpg") || p.endsWith(".jpeg")) return "image/jpeg";
        if (p.endsWith(".gif")) return "image/gif";
        if (p.endsWith(".svg")) return "image/svg+xml";
        if (p.endsWith(".webp")) return "image/webp";
        if (p.endsWith(".ico")) return "image/x-icon";
        if (p.endsWith(".mp3")) return "audio/mpeg";
        if (p.endsWith(".ogg")) return "audio/ogg";
        if (p.endsWith(".wav")) return "audio/wav";
        if (p.endsWith(".m4a")) return "audio/mp4";
        if (p.endsWith(".mp4")) return "video/mp4";
        if (p.endsWith(".webm")) return "video/webm";
        if (p.endsWith(".wasm")) return "application/wasm";
        if (p.endsWith(".ttf")) return "font/ttf";
        if (p.endsWith(".otf")) return "font/otf";
        if (p.endsWith(".woff")) return "font/woff";
        if (p.endsWith(".woff2")) return "font/woff2";
        if (p.endsWith(".xml")) return "application/xml; charset=utf-8";
        if (p.endsWith(".txt") || p.endsWith(".atlas")) return "text/plain; charset=utf-8";
        return "application/octet-stream";
    }
}
