package com.suso.listacompra;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.widget.RemoteViews;
import android.widget.RemoteViewsService;

import org.json.JSONException;
import org.json.JSONObject;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/** Widget de la pantalla de inicio: lo que falta por coger de la lista que se ve en la app. Al tocarlo, se abre. */
public class Widget extends AppWidgetProvider {

    /** Productos leídos con la app cerrada. Se borra cuando la app guarda su propia copia. */
    static final String ITEMS_FONDO = "itemsFondo";
    private static final String SECCIONES = "fruta,carne,pescado,charcuteria,lacteos,pan,despensa,congelados,bebidas,limpieza,higiene,mascotas,otros";

    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        for (int id : ids) pintar(c, m, id);
    }

    static void actualizar(Context c) {
        try {
            AppWidgetManager m = AppWidgetManager.getInstance(c);
            int[] ids = m == null ? null : m.getAppWidgetIds(new ComponentName(c, Widget.class));
            if (ids == null || ids.length == 0) return;
            for (int id : ids) pintar(c, m, id);
            m.notifyAppWidgetViewDataChanged(ids, R.id.w_lista);
        } catch (RuntimeException ignored) { }
    }

    private static void pintar(Context c, AppWidgetManager m, int id) {
        Contenido datos = leer(c);
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget);
        int n = datos.filas.size();
        v.setTextViewText(R.id.w_titulo, n == 0 ? datos.titulo : datos.titulo + " · " + n);
        v.setRemoteAdapter(R.id.w_lista, new Intent(c, Filas.class));
        v.setEmptyView(R.id.w_lista, R.id.w_vacio);
        Intent abrir = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        v.setOnClickPendingIntent(android.R.id.background, PendingIntent.getActivity(c, 2, abrir, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        // Las filas de una lista necesitan un intent que Android pueda completar.
        int mutable = Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0;
        v.setPendingIntentTemplate(R.id.w_lista, PendingIntent.getActivity(c, 3, abrir, PendingIntent.FLAG_UPDATE_CURRENT | mutable));
        m.updateAppWidget(id, v);
    }

    /* ---------------- Qué se enseña ---------------- */

    static final class Contenido {
        String titulo = "Lista de la compra";
        /** Cada fila es {nombre, cantidad}, en el orden de los pasillos. */
        final List<String[]> filas = new ArrayList<>();
    }

    static Contenido leer(Context c) {
        SharedPreferences p = c.getSharedPreferences("lista", Context.MODE_PRIVATE);
        Contenido res = new Contenido();
        JSONObject d = objeto(p.getString("cache", ""));
        JSONObject listas = d.optJSONObject("listas");
        if (listas == null || listas.length() == 0) return res;
        String l = objeto(p.getString("cfg", "")).optString("lista");
        if (listas.optJSONObject(l) == null) l = primera(listas);
        JSONObject lista = listas.optJSONObject(l);
        if (lista == null) return res;
        res.titulo = lista.optString("nombre", res.titulo);

        String fondo = p.getString(ITEMS_FONDO, "");
        JSONObject todos = fondo.isEmpty() ? d.optJSONObject("items") : objeto(fondo);
        JSONObject items = todos == null ? null : todos.optJSONObject(l);
        if (items == null) return res;

        JSONObject ajustes = d.optJSONObject("ajustes");
        String orden = lista.optString("secciones");
        if (orden.isEmpty() && ajustes != null) orden = ajustes.optString("orden");
        final List<String> pasillos = new ArrayList<>(Arrays.asList(orden.split(",")));
        for (String s : SECCIONES.split(",")) if (!pasillos.contains(s)) pasillos.add(s);

        List<JSONObject> pendientes = new ArrayList<>();
        for (Iterator<String> it = items.keys(); it.hasNext(); ) {
            JSONObject x = items.optJSONObject(it.next());
            if (x != null && !x.optBoolean("hecho") && !x.optString("nombre").isEmpty()) pendientes.add(x);
        }
        final Collator abc = Collator.getInstance(new Locale("es"));
        Collections.sort(pendientes, (a, b) -> {
            int dif = pasillo(pasillos, a) - pasillo(pasillos, b);
            return dif != 0 ? dif : abc.compare(a.optString("nombre"), b.optString("nombre"));
        });
        for (JSONObject x : pendientes) res.filas.add(new String[]{x.optString("nombre"), x.optString("cantidad")});
        return res;
    }

    private static int pasillo(List<String> pasillos, JSONObject x) {
        int i = pasillos.indexOf(x.optString("seccion"));
        return i >= 0 ? i : pasillos.indexOf("otros");
    }

    private static String primera(JSONObject listas) {
        String mejor = "";
        double orden = Double.MAX_VALUE;
        for (Iterator<String> it = listas.keys(); it.hasNext(); ) {
            String k = it.next();
            JSONObject x = listas.optJSONObject(k);
            if (x != null && x.optDouble("orden", 0) < orden) {
                orden = x.optDouble("orden", 0);
                mejor = k;
            }
        }
        return mejor;
    }

    private static JSONObject objeto(String s) {
        try { return new JSONObject(s); } catch (JSONException e) { return new JSONObject(); }
    }

    /* ---------------- Filas ---------------- */

    public static class Filas extends RemoteViewsService {
        @Override
        public RemoteViewsFactory onGetViewFactory(Intent i) { return new Fabrica(getApplicationContext()); }
    }

    private static class Fabrica implements RemoteViewsService.RemoteViewsFactory {
        private final Context c;
        private List<String[]> filas = new ArrayList<>();

        Fabrica(Context c) { this.c = c; }

        @Override public void onCreate() { }
        @Override public void onDataSetChanged() { filas = leer(c).filas; }
        @Override public void onDestroy() { }
        @Override public int getCount() { return filas.size(); }

        @Override
        public RemoteViews getViewAt(int i) {
            RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_fila);
            if (i < 0 || i >= filas.size()) return v;
            v.setTextViewText(R.id.w_nombre, filas.get(i)[0]);
            v.setTextViewText(R.id.w_cantidad, filas.get(i)[1]);
            v.setOnClickFillInIntent(R.id.w_fila, new Intent());
            return v;
        }

        @Override public RemoteViews getLoadingView() { return null; }
        @Override public int getViewTypeCount() { return 1; }
        @Override public long getItemId(int i) { return i; }
        @Override public boolean hasStableIds() { return false; }
    }
}
