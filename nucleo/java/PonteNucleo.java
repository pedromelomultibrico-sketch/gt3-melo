package nodomain.freeyourgadget.gadgetbridge.melo;

import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.Settings;
import android.content.pm.PackageManager;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.util.List;

import nodomain.freeyourgadget.gadgetbridge.BuildConfig;
import nodomain.freeyourgadget.gadgetbridge.GBApplication;
import nodomain.freeyourgadget.gadgetbridge.activities.ConfigureAlarms;
import nodomain.freeyourgadget.gadgetbridge.activities.ControlCenterv2;
import nodomain.freeyourgadget.gadgetbridge.activities.NotificationManagementActivity;
import nodomain.freeyourgadget.gadgetbridge.activities.SettingsActivity;
import nodomain.freeyourgadget.gadgetbridge.activities.appmanager.AppManagerActivity;
import nodomain.freeyourgadget.gadgetbridge.activities.charts.ActivityChartsActivity;
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsActivity;
import nodomain.freeyourgadget.gadgetbridge.activities.discovery.DiscoveryActivityV2;
import nodomain.freeyourgadget.gadgetbridge.database.DBHandler;
import nodomain.freeyourgadget.gadgetbridge.devices.BatteryLevelProvider;
import nodomain.freeyourgadget.gadgetbridge.devices.DeviceCoordinator;
import nodomain.freeyourgadget.gadgetbridge.entities.BatteryLevel;
import nodomain.freeyourgadget.gadgetbridge.devices.SampleProvider;
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice;
import nodomain.freeyourgadget.gadgetbridge.model.ActivityKind;
import nodomain.freeyourgadget.gadgetbridge.model.ActivitySample;
import nodomain.freeyourgadget.gadgetbridge.model.NotificationSpec;
import nodomain.freeyourgadget.gadgetbridge.model.NotificationType;
import nodomain.freeyourgadget.gadgetbridge.model.RecordedDataTypes;

/**
 * Ponte entre a interface web (JavaScript: window.Nucleo) e o Gadgetbridge.
 * Tudo o que a interface pode pedir ao relógio passa por aqui.
 */
public class PonteNucleo {
    private final MeloActivity act;
    private final WebView web;

    PonteNucleo(MeloActivity act, WebView web) {
        this.act = act;
        this.web = web;
    }

    private static final String PREFS = "melo";
    private static final String PREF_RELOGIO = "relogio_escolhido";

    /** Auscultadores, colunas e afins: não são relógios e não recebem máscaras. */
    private boolean eAudio(GBDevice d) {
        try {
            String t = d.getType().name().toUpperCase();
            return t.contains("BUD") || t.contains("HEADPHON") || t.contains("HEADSET")
                    || t.contains("EARPHONE") || t.contains("AIRPOD") || t.contains("SPEAKER")
                    || t.contains("SONY_WH") || t.contains("SONY_WF") || t.contains("SOUND");
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * O relógio com que a app trabalha. Respeita a escolha do Pedro; se não houver,
     * prefere um aparelho que não seja de áudio — senão a app acaba a falar com os
     * auscultadores, que aceitam tudo e não fazem nada.
     */
    private GBDevice relogio() {
        List<GBDevice> l = GBApplication.app().getDeviceManager().getDevices();
        if (l.isEmpty()) return null;
        String escolhido = act.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(PREF_RELOGIO, "");
        if (!escolhido.isEmpty()) {
            for (GBDevice d : l) if (escolhido.equals(d.getAddress())) return d;
        }
        for (GBDevice d : l) if (d.isInitialized() && !eAudio(d)) return d;
        for (GBDevice d : l) if (d.isConnected() && !eAudio(d)) return d;
        for (GBDevice d : l) if (!eAudio(d)) return d;
        for (GBDevice d : l) if (d.isInitialized()) return d;
        for (GBDevice d : l) if (d.isConnected()) return d;
        return l.get(0);
    }

    /** Fixa com que aparelho a app trabalha. Endereço vazio volta à escolha automática. */
    @JavascriptInterface
    public String escolherRelogio(String endereco) {
        try {
            act.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putString(PREF_RELOGIO, endereco == null ? "" : endereco).apply();
            return new JSONObject().put("ok", true).toString();
        } catch (Exception e) {
            return erro(e);
        }
    }

    private void naUi(Runnable r) {
        act.runOnUiThread(r);
    }

    private String erro(Exception e) {
        try {
            return new JSONObject().put("ok", false).put("erro", String.valueOf(e)).toString();
        } catch (Exception x) {
            return "{\"ok\":false}";
        }
    }

    private static final String OK = "{\"ok\":true}";
    private static final String SEM = "{\"ok\":false,\"erro\":\"sem relógio\"}";

    // ---------- informação ----------

    @JavascriptInterface
    public int versao() {
        return BuildConfig.VERSION_CODE;
    }

    @JavascriptInterface
    public String versaoNome() {
        return BuildConfig.VERSION_NAME;
    }

    /** Histórico da bateria do relógio: [[instante em segundos, nível], ...]. */
    @JavascriptInterface
    public String bateriaHistorico(int dias) {
        GBDevice d = relogio();
        if (d == null) return SEM;
        try (DBHandler db = GBApplication.acquireDB()) {
            long agora = System.currentTimeMillis();
            long desde = agora - (long) Math.max(1, dias) * 86400000L;
            List<BatteryLevel> l = new BatteryLevelProvider(d, db.getDaoSession()).getAllSamples(0, desde, agora);
            JSONArray arr = new JSONArray();
            for (BatteryLevel b : l) arr.put(new JSONArray().put(b.getTimestamp()).put(b.getLevel()));
            return new JSONObject().put("ok", true).put("amostras", arr).toString();
        } catch (Exception e) {
            return erro(e);
        }
    }

    // ---------- máscaras guardadas no telemóvel ----------

    /** Já pode ler a pasta Transferências? */
    @JavascriptInterface
    public boolean podeLerFicheiros() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) return Environment.isExternalStorageManager();
        return act.checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    /** Abre o ecrã do Android onde se dá essa autorização. */
    @JavascriptInterface
    public String pedirAcessoFicheiros() {
        naUi(() -> {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Intent i = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + act.getPackageName()));
                    act.startActivity(i);
                    Toast.makeText(act, "Autorize o acesso a todos os ficheiros e volte à app.", Toast.LENGTH_LONG).show();
                } else {
                    act.requestPermissions(new String[]{android.Manifest.permission.READ_EXTERNAL_STORAGE}, 4712);
                }
            } catch (Exception e) {
                Toast.makeText(act, "Não consegui abrir as definições: " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        });
        return OK;
    }

    /** Lista as máscaras (.hwt e .zip) que estão nas Transferências. */
    @JavascriptInterface
    public String transferencias() {
        try {
            JSONArray arr = new JSONArray();
            File[] pastas = new File[]{
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    act.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS),
                    new File(Environment.getExternalStorageDirectory(), "Download"),
            };
            java.util.HashSet<String> vistos = new java.util.HashSet<>();
            for (File dir : pastas) juntarFicheiros(dir, arr, vistos, 0);
            return new JSONObject().put("ok", true).put("podeLer", podeLerFicheiros()).put("ficheiros", arr).toString();
        } catch (Exception e) {
            return erro(e);
        }
    }

    private void juntarFicheiros(File dir, JSONArray arr, java.util.Set<String> vistos, int nivel) {
        if (dir == null || !dir.isDirectory() || nivel > 1 || arr.length() > 200) return;
        File[] fs = dir.listFiles();
        if (fs == null) return;
        for (File f : fs) {
            if (f.isDirectory()) { juntarFicheiros(f, arr, vistos, nivel + 1); continue; }
            String n = f.getName().toLowerCase();
            if (!(n.endsWith(".hwt") || n.endsWith(".zip") || n.endsWith(".hwt.zip"))) continue;
            if (f.length() < 5000 || f.length() > 25 * 1024 * 1024) continue;
            if (!vistos.add(f.getAbsolutePath())) continue;
            try {
                arr.put(new JSONObject()
                        .put("nome", f.getName())
                        .put("caminho", f.getAbsolutePath())
                        .put("tamanho", f.length())
                        .put("data", f.lastModified()));
            } catch (Exception ignored) { }
        }
    }

    /** Lê um desses ficheiros em base64, para a interface o poder abrir e enviar. */
    @JavascriptInterface
    public String lerTransferencia(String caminho) {
        try {
            File f = new File(caminho);
            if (!f.isFile() || f.length() > 25 * 1024 * 1024) return "{\"ok\":false,\"erro\":\"ficheiro inválido\"}";
            byte[] b = new byte[(int) f.length()];
            try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
                int lido = 0;
                while (lido < b.length) {
                    int n = in.read(b, lido, b.length - lido);
                    if (n <= 0) break;
                    lido += n;
                }
            }
            return new JSONObject().put("ok", true).put("nome", f.getName()).put("b64", Base64.encodeToString(b, Base64.NO_WRAP)).toString();
        } catch (Exception e) {
            return erro(e);
        }
    }

    /** Devolve (uma só vez) o ficheiro que abriu a app, em JSON: {nome, b64}. */
    @JavascriptInterface
    public String ficheiroPendente() {
        String f = act.ficheiroRecebido;
        act.ficheiroRecebido = null;
        return f == null ? "" : f;
    }

    @JavascriptInterface
    public String dispositivos() {
        try {
            JSONArray arr = new JSONArray();
            final GBDevice escolhido = relogio();
            for (GBDevice d : GBApplication.app().getDeviceManager().getDevices()) {
                JSONObject o = new JSONObject();
                o.put("nome", d.getAliasOrName());
                o.put("endereco", d.getAddress());
                o.put("modelo", d.getModel());
                o.put("firmware", d.getFirmwareVersion());
                o.put("estado", d.getState().name());
                o.put("estadoTexto", d.getStateString(act));
                o.put("ligado", d.isConnected());
                o.put("pronto", d.isInitialized());
                o.put("bateria", d.getBatteryLevel(0));
                o.put("audio", eAudio(d));
                o.put("usado", escolhido != null && escolhido.getAddress().equals(d.getAddress()));
                arr.put(o);
            }
            return new JSONObject().put("ok", true).put("dispositivos", arr).toString();
        } catch (Exception e) {
            return erro(e);
        }
    }

    /** Resumo e série (blocos de 15 min) entre dois instantes, em segundos Unix. */
    @JavascriptInterface
    public String dados(int desde, int ate) {
        GBDevice d = relogio();
        if (d == null) return SEM;
        try (DBHandler db = GBApplication.acquireDB()) {
            DeviceCoordinator c = d.getDeviceCoordinator();
            SampleProvider<? extends ActivitySample> sp = c.getSampleProvider(d, db.getDaoSession());
            List<? extends ActivitySample> amostras = sp.getAllActivitySamples(desde, ate);
            int passos = 0, sono = 0, fcUlt = -1, fcMin = 999, fcMax = -1;
            long fcSoma = 0;
            int fcN = 0;
            JSONArray serie = new JSONArray();
            int bloco = 900, blocoIni = -1, blocoPassos = 0, blocoFc = -1;
            for (ActivitySample s : amostras) {
                int st = s.getSteps();
                if (st > 0) passos += st;
                int hr = s.getHeartRate();
                if (hr > 0 && hr < 255) {
                    fcUlt = hr;
                    fcMin = Math.min(fcMin, hr);
                    fcMax = Math.max(fcMax, hr);
                    fcSoma += hr;
                    fcN++;
                }
                ActivityKind k = s.getKind();
                if (k == ActivityKind.LIGHT_SLEEP || k == ActivityKind.DEEP_SLEEP || k == ActivityKind.REM_SLEEP) sono++;
                int t = s.getTimestamp() - (s.getTimestamp() % bloco);
                if (t != blocoIni) {
                    if (blocoIni >= 0) serie.put(new JSONArray().put(blocoIni).put(blocoPassos).put(blocoFc));
                    blocoIni = t;
                    blocoPassos = 0;
                    blocoFc = -1;
                }
                if (st > 0) blocoPassos += st;
                if (hr > 0 && hr < 255) blocoFc = hr;
            }
            if (blocoIni >= 0) serie.put(new JSONArray().put(blocoIni).put(blocoPassos).put(blocoFc));
            JSONObject o = new JSONObject();
            o.put("ok", true);
            o.put("passos", passos);
            o.put("minutosSono", sono);
            o.put("fcAtual", fcUlt);
            o.put("fcMin", fcN > 0 ? fcMin : -1);
            o.put("fcMax", fcMax);
            o.put("fcMedia", fcN > 0 ? (int) (fcSoma / fcN) : -1);
            o.put("amostras", amostras.size());
            o.put("serie", serie);
            return o.toString();
        } catch (Exception e) {
            return erro(e);
        }
    }

    // ---------- ações no relógio ----------

    @JavascriptInterface
    public String ligar() {
        try {
            GBDevice d = relogio();
            if (d == null) return "{\"ok\":false,\"erro\":\"sem relógio emparelhado\"}";
            GBApplication.deviceService(d).connect();
            return OK;
        } catch (Exception e) {
            return erro(e);
        }
    }

    /** Estado do vigia da ligação, para a interface poder mostrar o interruptor. */
    @JavascriptInterface
    public String vigia() {
        try {
            return new JSONObject().put("ok", true)
                    .put("ligado", MeloVigia.ligado(act)).toString();
        } catch (Exception e) {
            return erro(e);
        }
    }

    /** Liga ou desliga a religação automática. */
    @JavascriptInterface
    public String vigiaLigar(boolean ligar) {
        try {
            MeloVigia.definirLigado(act, ligar);
            if (ligar) MeloVigia.tentarLigar(act);
            return new JSONObject().put("ok", true).put("ligado", ligar).toString();
        } catch (Exception e) {
            return erro(e);
        }
    }

    /** Reposição de fábrica do relógio, enviada sozinha assim que a ligação ficar completa. */
    @JavascriptInterface
    public String resetAoLigar(boolean ligar) {
        try {
            MeloVigia.definirReset(act, ligar);
            if (ligar) MeloVigia.vigiarReset(act, null);
            return new JSONObject().put("ok", true).put("pendente", ligar).toString();
        } catch (Exception e) {
            return erro(e);
        }
    }

    @JavascriptInterface
    public String resetEstado() {
        try {
            android.content.SharedPreferences p = act.getSharedPreferences("melo", android.content.Context.MODE_PRIVATE);
            return new JSONObject().put("ok", true).put("pendente", MeloVigia.resetPendente(act))
                    .put("enviadoEm", p.getLong("reset_enviado_em", 0)).toString();
        } catch (Exception e) {
            return erro(e);
        }
    }

    /** Bolsa no pulso: estado (ligada, endereço, último boletim enviado). */
    @JavascriptInterface
    public String bolsa() {
        try {
            return new JSONObject().put("ok", true)
                    .put("ligada", MeloBolsa.ligada(act))
                    .put("url", MeloBolsa.url(act))
                    .put("ultimo", MeloBolsa.ultimo(act)).toString();
        } catch (Exception e) {
            return erro(e);
        }
    }

    /** Liga ou desliga o envio do resultado do MT5 para o mostrador (de minuto a minuto). */
    @JavascriptInterface
    public String bolsaLigar(boolean ligar) {
        try {
            MeloBolsa.definirLigada(act, ligar);
            return new JSONObject().put("ok", true).put("ligada", ligar).toString();
        } catch (Exception e) {
            return erro(e);
        }
    }

    /** Endereço completo ou só a chave de leitura do conector MT5. */
    @JavascriptInterface
    public String bolsaUrl(String v) {
        try {
            MeloBolsa.definirUrl(act, v);
            return new JSONObject().put("ok", true).put("url", MeloBolsa.url(act)).toString();
        } catch (Exception e) {
            return erro(e);
        }
    }

    /** Uma ronda já, para testar. Devolve o boletim enviado ao relógio. */
    @JavascriptInterface
    public String bolsaAgora() {
        try {
            return new JSONObject().put("ok", true).put("enviado", MeloBolsa.ronda(act)).toString();
        } catch (Exception e) {
            return erro(e);
        }
    }

    @JavascriptInterface
    public String sincronizar() {
        try {
            GBDevice d = relogio();
            if (d == null) return SEM;
            GBApplication.deviceService(d).onFetchRecordedData(RecordedDataTypes.TYPE_SYNC);
            return OK;
        } catch (Exception e) {
            return erro(e);
        }
    }

    @JavascriptInterface
    public String encontrar(boolean ligarVibracao) {
        try {
            GBDevice d = relogio();
            if (d == null) return SEM;
            GBApplication.deviceService(d).onFindDevice(ligarVibracao);
            return OK;
        } catch (Exception e) {
            return erro(e);
        }
    }

    @JavascriptInterface
    public String acertarHora() {
        try {
            GBDevice d = relogio();
            if (d == null) return SEM;
            GBApplication.deviceService(d).onSetTime();
            return OK;
        } catch (Exception e) {
            return erro(e);
        }
    }

    @JavascriptInterface
    public String notificar(String titulo, String texto) {
        try {
            GBDevice d = relogio();
            if (d == null) return SEM;
            NotificationSpec n = new NotificationSpec();
            n.setTitle(titulo);
            n.setBody(texto);
            n.setSourceName("GT3 Melo");
            n.setType(NotificationType.UNKNOWN);
            GBApplication.deviceService(d).onNotification(n);
            return OK;
        } catch (Exception e) {
            return erro(e);
        }
    }

    /** Recebe um ficheiro (base64) — máscara .hwt, app, música, rota GPX — e envia-o para o relógio. */
    @JavascriptInterface
    public String instalar(String nome, String base64) {
        try {
            GBDevice d = relogio();
            if (d == null || !d.isInitialized()) return "{\"ok\":false,\"erro\":\"relógio não está ligado\"}";
            File dir = new File(act.getCacheDir(), "raw");
            dir.mkdirs();
            File f = new File(dir, nome.replaceAll("[^\\w.\\-]", "_"));
            try (FileOutputStream out = new FileOutputStream(f)) {
                out.write(Base64.decode(base64, Base64.DEFAULT));
            }
            GBApplication.deviceService(d).onInstallApp(Uri.fromFile(f), new Bundle());
            return OK;
        } catch (Exception e) {
            return erro(e);
        }
    }

    /** Guarda um ficheiro na pasta Transferências do telemóvel (ou na pasta da app). */
    @JavascriptInterface
    public String guardar(String nome, String base64) {
        String limpo = nome.replaceAll("[^\\w.\\-]", "_");
        File[] pastas = new File[]{
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                act.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
        };
        Exception ultimo = null;
        for (File dir : pastas) {
            try {
                if (dir == null) continue;
                dir.mkdirs();
                File f = new File(dir, limpo);
                try (FileOutputStream out = new FileOutputStream(f)) {
                    out.write(Base64.decode(base64, Base64.DEFAULT));
                }
                return new JSONObject().put("ok", true).put("caminho", f.getAbsolutePath()).toString();
            } catch (Exception e) {
                ultimo = e;
            }
        }
        return erro(ultimo == null ? new Exception("sem pasta") : ultimo);
    }

    @JavascriptInterface
    public void aviso(String texto) {
        naUi(() -> Toast.makeText(act, texto, Toast.LENGTH_SHORT).show());
    }

    @JavascriptInterface
    public void recarregar() {
        naUi(act::carregar);
    }

    /** Abre um ecrã nativo do Gadgetbridge. */
    @JavascriptInterface
    public String abrir(String ecra) {
        final GBDevice d = relogio();
        naUi(() -> {
            try {
                Intent i;
                switch (ecra) {
                    case "emparelhar": i = new Intent(act, DiscoveryActivityV2.class); break;
                    case "avancado": i = new Intent(act, ControlCenterv2.class); break;
                    case "notificacoes": i = new Intent(act, NotificationManagementActivity.class); break;
                    case "definicoes_app": i = new Intent(act, SettingsActivity.class); break;
                    case "alarmes": i = new Intent(act, ConfigureAlarms.class); break;
                    case "graficos": i = new Intent(act, ActivityChartsActivity.class); break;
                    case "mostradores": i = new Intent(act, AppManagerActivity.class); break;
                    case "definicoes_relogio":
                        i = new Intent(act, DeviceSettingsActivity.class);
                        // sem isto o ecrã rebenta: é preciso dizer-lhe de onde vem
                        i.putExtra(DeviceSettingsActivity.MENU_ENTRY_POINT, DeviceSettingsActivity.MENU_ENTRY_POINTS.DEVICE_SETTINGS);
                        break;
                    case "bateria": i = new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS); break;
                    default: return;
                }
                // estes ecrãs precisam de um aparelho; sem ele rebentam
                if (d == null && !"emparelhar".equals(ecra) && !"bateria".equals(ecra)
                        && !"definicoes_app".equals(ecra) && !"avancado".equals(ecra)) {
                    Toast.makeText(act, "Emparelhe primeiro um relógio.", Toast.LENGTH_LONG).show();
                    return;
                }
                if (d != null) i.putExtra(GBDevice.EXTRA_DEVICE, d);
                act.startActivity(i);
            } catch (Exception e) {
                Toast.makeText(act, "Não foi possível abrir: " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        });
        return OK;
    }

    // ---------- atualizador do núcleo ----------

    /** Descarrega o APK novo e abre o instalador do Android (um toque). */
    @JavascriptInterface
    public String atualizar(String urlApk) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !act.getPackageManager().canRequestPackageInstalls()) {
                naUi(() -> {
                    Toast.makeText(act, "Autorize a instalação a partir do GT3 Melo e toque de novo em Atualizar.", Toast.LENGTH_LONG).show();
                    act.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + act.getPackageName())));
                });
                return "{\"ok\":false,\"erro\":\"falta autorização para instalar\"}";
            }
            final File destino = new File(act.getExternalCacheDir(), "gt3-melo.apk");
            if (destino.exists()) destino.delete();
            DownloadManager dm = (DownloadManager) act.getSystemService(Context.DOWNLOAD_SERVICE);
            DownloadManager.Request r = new DownloadManager.Request(Uri.parse(urlApk));
            r.setTitle("GT3 Melo — atualização");
            r.setDestinationUri(Uri.fromFile(destino));
            r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE);
            final long id = dm.enqueue(r);
            BroadcastReceiver fim = new BroadcastReceiver() {
                @Override
                public void onReceive(Context c, Intent intent) {
                    if (intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1) != id) return;
                    try { act.unregisterReceiver(this); } catch (Exception ignored) { }
                    try {
                        File dir = new File(act.getCacheDir(), "raw");
                        dir.mkdirs();
                        File local = new File(dir, "gt3-melo.apk");
                        try (java.io.InputStream in = new java.io.FileInputStream(destino);
                             FileOutputStream out = new FileOutputStream(local)) {
                            byte[] buf = new byte[65536];
                            int n;
                            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                        }
                        Uri u = FileProvider.getUriForFile(act, act.getPackageName() + ".screenshot_provider", local);
                        Intent inst = new Intent(Intent.ACTION_VIEW);
                        inst.setDataAndType(u, "application/vnd.android.package-archive");
                        inst.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                        act.startActivity(inst);
                    } catch (Exception e) {
                        Toast.makeText(act, "Falhou a instalação: " + e.getMessage(), Toast.LENGTH_LONG).show();
                    }
                }
            };
            IntentFilter filtro = new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE);
            if (Build.VERSION.SDK_INT >= 33) {
                act.registerReceiver(fim, filtro, Context.RECEIVER_EXPORTED);
            } else {
                act.registerReceiver(fim, filtro);
            }
            return OK;
        } catch (Exception e) {
            return erro(e);
        }
    }
}
