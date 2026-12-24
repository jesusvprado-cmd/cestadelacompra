package com.suso.listacompra;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;
import java.util.TreeMap;

/**
 * Con la app cerrada: envía los cambios que se apuntaron sin cobertura y avisa
 * de lo que ha añadido la otra persona. Android no deja repetirlo antes de 15 minutos.
 */
public class Sincronizar extends JobService {

    private static final int ID_PERIODICO = 7003;
    private static final int ID_ENVIO = 7004;
    private static final int ID_NOTIF = 7005;
    private static final String CANAL = "cambios";
    private static final String JSON = "{\"Content-Type\":\"application/json\"}";
    private static final int ESPERA = 20000;
    private static final Object candado = new Object();

    static void programar(Context c) {
        try {
            JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js == null || js.getPendingJob(ID_PERIODICO) != null) return;
            js.schedule(base(c, ID_PERIODICO).setPeriodic(15L * 60 * 1000).build());
        } catch (Exception ignored) { }
    }

    /** Al salir de la app con cambios sin enviar: se mandan en cuanto haya internet. */
    static void enviarCuandoHayaRed(Context c) {
        if (pendientes(prefs(c)).length() == 0) return;
        try {
            JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js != null) js.schedule(base(c, ID_ENVIO).build());
        } catch (Exception ignored) { }
    }

    private static JobInfo.Builder base(Context c, int id) {
        return new JobInfo.Builder(id, new ComponentName(c, Sincronizar.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true);
    }

    @Override
    public boolean onStartJob(final JobParameters params) {
        new Thread(() -> {
            boolean enviado = true;
            try {
                enviado = trabajar(this);
            } catch (Exception ignored) {
            } finally {
                jobFinished(params, !enviado && params.getJobId() == ID_ENVIO);
            }
        }).start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return true;
    }

    /** Devuelve false si quedan cambios por enviar. */
    static boolean trabajar(Context c) throws Exception {
        synchronized (candado) {
            SharedPreferences p = prefs(c);
            JSONObject cfg = new JSONObject(p.getString("cfg", "{}"));
            String db = cfg.optString("db"), hogar = cfg.optString("hogar");
            if (!db.startsWith("http") || hogar.isEmpty()) return true;
            String url = db.replaceAll("/+$", "") + "/hogares/" + hogar;
            if (!enviarPendientes(p, url)) return false;
            if (!MainActivity.visible) mirarNovedades(c, p, url, cfg.optString("nombre"));
            return true;
        }
    }

    /* ---------------- Enviar lo apuntado sin cobertura ---------------- */

    private static boolean enviarPendientes(SharedPreferences p, String url) throws Exception {
        // Si la pantalla sigue en memoria, la cola es suya: la envía ella, para no mandarlo dos veces.
        for (int i = 0; MainActivity.enviarDesdePantalla() && pendientes(p).length() > 0; i++) {
            if (i == 20) return false;
            Thread.sleep(1000);
        }
        JSONArray cola;
        while ((cola = pendientes(p)).length() > 0) {
            if (MainActivity.enMemoria()) return false; // se ha abierto la app: sigue ella
            JSONObject op = cola.getJSONObject(0);
            String ruta = op.optString("p"), metodo = op.getString("m");
            Red.Respuesta r = Red.pedir(metodo, url + (ruta.isEmpty() ? "" : "/" + ruta) + ".json",
                    metodo.equals("DELETE") ? null : comoJson(op.opt("v")), JSON, ESPERA);
            if (!r.bien() && r.codigo != 400) return false; // 400: Firebase no lo aceptará nunca
            if (MainActivity.enMemoria()) return false;
            cola.remove(0);
            p.edit().putString("pend", cola.toString()).commit();
        }
        return true;
    }

    private static JSONArray pendientes(SharedPreferences p) {
        try { return new JSONArray(p.getString("pend", "[]")); }
        catch (JSONException e) { return new JSONArray(); }
    }

    private static String comoJson(Object v) {
        if (v == null) return "null";
        return v instanceof String ? JSONObject.quote((String) v) : v.toString();
    }

    /* ---------------- Avisar de lo que ha añadido el otro móvil ---------------- */

    private static void mirarNovedades(Context c, SharedPreferences p, String url, String yo) throws Exception {
        String cache = p.getString("cache", "");
        if (cache.isEmpty()) return; // aún no se ha cargado la lista en este móvil
        Red.Respuesta r = Red.pedir("GET", url + "/items.json", null, null, ESPERA);
        if (!r.bien()) return;
        JSONObject ahora = r.texto.trim().equals("null") ? new JSONObject() : new JSONObject(r.texto);
        Set<String> vistos = deOtros(new JSONObject(cache).optJSONObject("items"), yo).keySet();
        Set<String> avisados = p.getStringSet("avisados", new HashSet<>());

        TreeMap<String, JSONObject> nuevos = deOtros(ahora, yo);
        nuevos.keySet().removeAll(vistos);
        if (MainActivity.visible) return; // la ha abierto mientras tanto
        p.edit().putString(Widget.ITEMS_FONDO, ahora.toString()).apply();
        Widget.actualizar(c);
        if (nuevos.isEmpty()) quitarAviso(c);
        else if (!avisados.containsAll(nuevos.keySet())) avisar(c, nuevos);
        p.edit().putStringSet("avisados", new HashSet<>(nuevos.keySet())).apply();
    }

    /** Productos por coger que ha añadido otra persona. La fecha va en la clave: volver a añadirlo también cuenta. */
    private static TreeMap<String, JSONObject> deOtros(JSONObject items, String yo) {
        TreeMap<String, JSONObject> res = new TreeMap<>();
        if (items == null) return res;
        for (Iterator<String> ls = items.keys(); ls.hasNext(); ) {
            String l = ls.next();
            JSONObject lista = items.optJSONObject(l);
            if (lista == null) continue;
            for (Iterator<String> is = lista.keys(); is.hasNext(); ) {
                String i = is.next();
                JSONObject it = lista.optJSONObject(i);
                if (it == null || it.optBoolean("hecho") || it.optString("nombre").isEmpty()) continue;
                String por = it.optString("por");
                if (por.isEmpty() || por.equals(yo)) continue;
                res.put(l + "/" + i + "@" + it.optLong("creado"), it);
            }
        }
        return res;
    }

    private static void avisar(Context c, TreeMap<String, JSONObject> nuevos) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        if (Build.VERSION.SDK_INT >= 26)
            nm.createNotificationChannel(new NotificationChannel(CANAL, "Cambios en la lista", NotificationManager.IMPORTANCE_DEFAULT));
        Set<String> quienes = new HashSet<>();
        StringBuilder que = new StringBuilder();
        for (JSONObject it : nuevos.values()) {
            quienes.add(it.optString("por"));
            if (que.length() > 0) que.append(", ");
            que.append(it.optString("nombre"));
            if (!it.optString("cantidad").isEmpty()) que.append(" (").append(it.optString("cantidad")).append(')');
        }
        int n = nuevos.size();
        String cuantos = n == 1 ? "1 producto" : n + " productos";
        String titulo = quienes.size() == 1 ? quienes.iterator().next() + " ha añadido " + cuantos : cuantos + " en la lista";
        Intent abrir = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(c, 1, abrir, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CANAL) : new Notification.Builder(c);
        b.setSmallIcon(R.drawable.ic_notif)
                .setContentTitle(titulo)
                .setContentText(que)
                .setStyle(new Notification.BigTextStyle().bigText(que))
                .setContentIntent(pi)
                .setAutoCancel(true);
        try { nm.notify(ID_NOTIF, b.build()); } catch (SecurityException ignored) { }
    }

    /** Al abrir la app ya se ve todo: fuera el aviso. */
    static void vistoTodo(Context c) {
        prefs(c).edit().remove("avisados").apply();
        quitarAviso(c);
    }

    private static void quitarAviso(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) nm.cancel(ID_NOTIF);
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("lista", Context.MODE_PRIVATE);
    }
}
