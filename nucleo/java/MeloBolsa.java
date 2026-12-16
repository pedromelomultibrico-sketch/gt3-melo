package nodomain.freeyourgadget.gadgetbridge.melo;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.SystemClock;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Bolsa no pulso — resultado da posição e capital do MT5 no mostrador do GT 3.
 *
 * COMO FUNCIONA. Um mostrador do GT 3 não vai à internet. O único dado de fora
 * que o relógio aceita é o tempo meteorológico, que o telemóvel lhe envia. Por
 * isso, de minuto a minuto, este recetor pede ao Worker conector-mt5 (rota
 * /relogio) um "boletim" já no formato do Gadgetbridge — cidade = texto com o
 * resultado e o capital, temperatura = resultado em euros, sol no ganho e
 * chuva na perda — e entrega-o ao recetor de tempo do próprio Gadgetbridge
 * (GenericWeatherReceiver), que o envia ao relógio. Atualizar o tempo não faz
 * vibrar o relógio.
 *
 * Está declarado no manifesto (como o vigia), para acordar com a app fechada.
 * Liga e desliga pela interface (PonteNucleo.bolsaLigar); vem desligado.
 */
public class MeloBolsa extends BroadcastReceiver {

    public static final String ACAO = "ao.melo.gt3.BOLSA";
    private static final String ACAO_TEMPO = "nodomain.freeyourgadget.gadgetbridge.ACTION_GENERIC_WEATHER";

    private static final String PREFS = "melo";
    public static final String PREF_LIGADA = "bolsa_ligada";
    public static final String PREF_URL = "bolsa_url";
    private static final String PREF_ULTIMO = "bolsa_ultimo";

    private static final String BASE = "https://conector-mt5.pedromelomultibrico.workers.dev/";
    private static final long INTERVALO = 60 * 1000L;
    private static final int PEDIDO = 7313;

    @Override
    public void onReceive(final Context ctx, Intent intent) {
        if (!ligada(ctx)) return;
        agendar(ctx);
        final PendingResult pr = goAsync();
        new Thread(() -> {
            try {
                ronda(ctx);
            } catch (Exception ignored) {
            } finally {
                try { pr.finish(); } catch (Exception ignored) { }
            }
        }).start();
    }

    /** Uma ronda: pede o boletim e entrega-o ao Gadgetbridge. Devolve o texto enviado. */
    public static String ronda(Context ctx) throws Exception {
        String endereco = url(ctx);
        if (endereco.isEmpty()) return "sem endereço";
        HttpURLConnection c = (HttpURLConnection) new URL(endereco).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(8000);
        c.setRequestProperty("Cache-Control", "no-cache");
        int code = c.getResponseCode();
        if (code != 200) return "Worker respondeu " + code;
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"))) {
            String l;
            while ((l = r.readLine()) != null) sb.append(l);
        }
        String json = sb.toString();
        Intent t = new Intent(ACAO_TEMPO);
        t.setPackage(ctx.getPackageName());
        t.putExtra("WeatherJson", json);
        ctx.sendBroadcast(t);
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(PREF_ULTIMO, System.currentTimeMillis() + "|" + json).apply();
        return json;
    }

    public static boolean ligada(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(PREF_LIGADA, false);
    }

    public static void definirLigada(Context ctx, boolean v) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(PREF_LIGADA, v).apply();
        if (v) {
            agendar(ctx);
            new Thread(() -> { try { ronda(ctx); } catch (Exception ignored) { } }).start();
        } else {
            cancelar(ctx);
        }
    }

    /** O endereço completo pode vir pronto; se vier só a chave, monta-se com a base. */
    public static String url(Context ctx) {
        String v = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(PREF_URL, "");
        if (v == null) return "";
        v = v.trim();
        if (v.isEmpty()) return "";
        if (v.startsWith("http")) return v;
        return BASE + v + "/relogio";
    }

    public static void definirUrl(Context ctx, String v) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(PREF_URL, v == null ? "" : v.trim()).apply();
    }

    public static String ultimo(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(PREF_ULTIMO, "");
    }

    private static PendingIntent pi(Context ctx) {
        Intent i = new Intent(ctx, MeloBolsa.class).setAction(ACAO);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(ctx, PEDIDO, i, flags);
    }

    public static void agendar(Context ctx) {
        try {
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            long quando = SystemClock.elapsedRealtime() + INTERVALO;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, quando, pi(ctx));
            } else {
                am.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, quando, pi(ctx));
            }
        } catch (Exception ignored) {
        }
    }

    public static void cancelar(Context ctx) {
        try {
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            if (am != null) am.cancel(pi(ctx));
        } catch (Exception ignored) {
        }
    }
}
