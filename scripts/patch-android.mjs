// Runs after `cap add android`: release signing, version from CI, full-screen activity.
// Fails loudly if the generated template ever changes shape.
import fs from "fs";
import path from "path";

const die = (m) => { console.error("patch-android: " + m); process.exit(1); };
const gradleFile = "android/app/build.gradle";
if (!fs.existsSync(gradleFile)) die("missing " + gradleFile);
let g = fs.readFileSync(gradleFile, "utf8");

if (!/versionCode\s+\d+/.test(g)) die("versionCode not found");
g = g.replace(/versionCode\s+\d+/, 'versionCode Integer.parseInt(System.getenv("VERSION_CODE") ?: "1")');
if (!/versionName\s+"[^"]*"/.test(g)) die("versionName not found");
g = g.replace(/versionName\s+"[^"]*"/, 'versionName(System.getenv("VERSION_NAME") ?: "1.0.0")');

if (!/^android\s*\{/m.test(g)) die("android block not found");
g = g.replace(/^android\s*\{/m, `android {
    signingConfigs {
        release {
            // The keystore file is in the repo but encrypted (PKCS12); its password lives only
            // in the KEYSTORE_PASSWORD GitHub secret and with the owner.
            if (System.getenv("KEYSTORE_PASSWORD")) {
                storeFile file("../../signing/kashf-release.p12")
                storeType "pkcs12"
                storePassword System.getenv("KEYSTORE_PASSWORD")
                keyAlias "kashf"
                keyPassword System.getenv("KEYSTORE_PASSWORD")
            }
        }
    }`);
if (!/buildTypes\s*\{\s*release\s*\{/.test(g)) die("release buildType not found");
g = g.replace(/buildTypes\s*\{\s*release\s*\{/, (m) => m + `
            if (System.getenv("KEYSTORE_PASSWORD")) { signingConfig signingConfigs.release }`);
fs.writeFileSync(gradleFile, g);

// Full-screen (immersive) activity: no status/navigation bar, swipe from the edge shows them briefly.
const find = (dir) => {
  for (const f of fs.readdirSync(dir, { withFileTypes: true })) {
    const p = path.join(dir, f.name);
    if (f.isDirectory()) { const r = find(p); if (r) return r; }
    else if (f.name === "MainActivity.java") return p;
  }
  return null;
};
const act = find("android/app/src/main/java");
if (!act) die("MainActivity.java not found");
const pkg = (fs.readFileSync(act, "utf8").match(/^package\s+([\w.]+);/m) || [])[1];
if (!pkg) die("package line not found");
fs.writeFileSync(act, `package ${pkg};

import android.os.Bundle;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {
    @Override
    public void onCreate(Bundle savedInstanceState) {
        registerPlugin(TahweelatPlugin.class);
        super.onCreate(savedInstanceState);
        hideSystemBars();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemBars();
    }

    private void hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        WindowInsetsControllerCompat c = WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        c.hide(WindowInsetsCompat.Type.systemBars());
        c.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
    }
}
`);
// The link with the transfers app (com.tarek.tahweelat) on the same phone. No network: a direct call between the two apps,
// and only when that app carries its own signature.
fs.writeFileSync(path.join(path.dirname(act), "TahweelatPlugin.java"), `package ${pkg};

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

@CapacitorPlugin(name = "Tahweelat")
public class TahweelatPlugin extends Plugin {
    private static final String APP = "com.tarek.tahweelat", AUTH = APP + ".link";
    private static final String CERT = "FF661F6E7AF1252880EC1A63E415840E3E36BA37D053857F92ACC61254F17BDF";

    private boolean known() {
        Context c = getContext();
        PackageManager pm = c.getPackageManager();
        ProviderInfo p = pm.resolveContentProvider(AUTH, 0);
        if (p == null || !APP.equals(p.packageName)) return false;
        if ((c.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0) return true; // emulator test build
        if (Build.VERSION.SDK_INT < 28) return false;
        byte[] d = new byte[32];
        for (int i = 0; i < 32; i++) d[i] = (byte) Integer.parseInt(CERT.substring(2 * i, 2 * i + 2), 16);
        return pm.hasSigningCertificate(APP, d, PackageManager.CERT_INPUT_SHA256);
    }

    private void run(PluginCall call, String method, String arg) {
        JSObject r = new JSObject();
        try {
            if (!known()) { r.put("linked", false); call.resolve(r); return; }
            Bundle b = null;
            // An "unstable" client: if the other app is closed during the call, this one stays open.
            android.content.ContentProviderClient c = getContext().getContentResolver().acquireUnstableContentProviderClient(Uri.parse("content://" + AUTH));
            if (c != null) try { b = c.call(method, arg, null); } finally { c.close(); }
            r.put("linked", b != null);
            r.put("payments", b == null ? "[]" : b.getString("payments", "[]"));
            call.resolve(r);
        } catch (RuntimeException | android.os.RemoteException e) { call.reject(String.valueOf(e.getMessage())); }
    }

    @PluginMethod public void sync(PluginCall call) { run(call, "sync", call.getString("students", "[]")); }
    @PluginMethod public void ack(PluginCall call) { run(call, "ack", call.getString("keys", "[]")); }
}
`);
const mf = "android/app/src/main/AndroidManifest.xml";
let m = fs.readFileSync(mf, "utf8");
if (!m.includes("</manifest>")) die("manifest not found");
if (!m.includes("com.tarek.tahweelat")) m = m.replace("</manifest>", `    <queries><package android:name="com.tarek.tahweelat"/></queries>
</manifest>`);
fs.writeFileSync(mf, m);
console.log("patch-android: ok (" + pkg + ")");
