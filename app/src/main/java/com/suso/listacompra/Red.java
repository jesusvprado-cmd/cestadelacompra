package com.suso.listacompra;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpRetryException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.Locale;

/** Peticiones a internet, para la pantalla y para el trabajo en segundo plano. */
final class Red {

    /** Código HTTP (0 si no hubo conexión) y texto de la respuesta. */
    static final class Respuesta {
        final int codigo;
        final String texto;

        Respuesta(int codigo, String texto) {
            this.codigo = codigo;
            this.texto = texto;
        }

        boolean bien() { return codigo >= 200 && codigo < 300; }
    }

    private Red() { }

    static Respuesta pedir(String metodo, String url, String cuerpo, String cabeceras, int esperaLectura) {
        int code = 0;
        String txt;
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(esperaLectura);
            String m = metodo == null ? "GET" : metodo.toUpperCase(Locale.ROOT);
            if (m.equals("PATCH")) {
                // HttpURLConnection no admite PATCH: Firebase acepta POST + esta cabecera
                c.setRequestMethod("POST");
                c.setRequestProperty("X-HTTP-Method-Override", "PATCH");
            } else {
                c.setRequestMethod(m);
            }
            if (cabeceras != null && !cabeceras.isEmpty()) {
                JSONObject h = new JSONObject(cabeceras);
                Iterator<String> it = h.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    c.setRequestProperty(k, h.getString(k));
                }
            }
            if (cuerpo != null && !cuerpo.isEmpty() && !m.equals("GET") && !m.equals("DELETE")) {
                byte[] datos = cuerpo.getBytes(StandardCharsets.UTF_8);
                c.setDoOutput(true);
                c.setFixedLengthStreamingMode(datos.length);
                try (OutputStream os = c.getOutputStream()) { os.write(datos); }
            }
            code = c.getResponseCode();
            InputStream is = code >= 400 ? c.getErrorStream() : c.getInputStream();
            txt = is == null ? "" : leer(is);
        } catch (HttpRetryException e) {
            // Un 401 en una petición con cuerpo llega como excepción: no es falta de conexión.
            code = e.responseCode();
            txt = "HttpRetryException: " + e.getMessage();
        } catch (Exception e) {
            code = 0;
            txt = e.getClass().getSimpleName() + ": " + e.getMessage();
        } finally {
            if (c != null) c.disconnect();
        }
        return new Respuesta(code, txt);
    }

    static String leer(InputStream is) throws IOException {
        BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        char[] buf = new char[8192];
        int n;
        while ((n = br.read(buf)) > 0) sb.append(buf, 0, n);
        br.close();
        return sb.toString();
    }
}
