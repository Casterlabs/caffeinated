package co.casterlabs.caffeinated.window.jcef;

import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import org.cef.CefApp;
import org.cef.CefClient;
import org.cef.CefSettings;
import org.cef.CefSettings.LogSeverity;
import org.cef.callback.CefSchemeRegistrar;

import com.sun.jna.Library;
import com.sun.jna.Native;

import app.saucer.ntv.util.SaucerResourceUtil;
import co.casterlabs.commons.io.streams.StreamUtil;
import co.casterlabs.commons.platform.OSDistribution;
import co.casterlabs.commons.platform.Platform;
import lombok.SneakyThrows;
import me.friwi.jcefmaven.CefAppBuilder;
import me.friwi.jcefmaven.EnumProgress;
import me.friwi.jcefmaven.IProgressHandler;
import me.friwi.jcefmaven.MavenCefAppHandlerAdapter;

class _CefUtil {
    public static final File bundleDirectory = new File("cef_bundle");

    public static final boolean ENABLE_OSR = false;

    static {
        try {
            CefAppBuilder builder = new CefAppBuilder();

            builder.addJcefArgs(
                "--disable-http-cache",
                "--disable-web-security", // Gross workaround for CORS issues between custom schemes and localhost.
                "--autoplay-policy=no-user-gesture-required",
                "--js-flags=--expose-gc"
            );
            if (Platform.osDistribution == OSDistribution.LINUX) {
                // AWT only speaks X11, so on a Wayland session it runs under XWayland.
                // Chromium would otherwise pick the Wayland backend on its own and then
                // fail to parent the browser to our (X11) frame, leaving it blank.
                builder.addJcefArgs("--ozone-platform=x11");

                // Chromium would otherwise fetch its cookie encryption key from the
                // desktop keyring on every start. That's the same "Chromium Safe
                // Storage" entry the user's actual browser uses, and it means a
                // KWallet/GNOME Keyring unlock or setup prompt on systems where the
                // keyring isn't already open. We don't keep anything in there worth
                // the trouble.
                builder.addJcefArgs("--password-store=basic");

                // JCEF tells its helper processes about our custom scheme through a temp
                // file, but it builds that path as <temp dir> + "jcef-p<pid>_scheme.tmp"
                // without a separator. On Linux the temp dir is $TMPDIR (or "/tmp") which
                // normally has no trailing slash, so the file never gets written, the
                // helpers never learn about app:// and the network service rejects every
                // request for it (blank window). Making $TMPDIR end with a slash for us
                // and our children works around it.
                String tmpDir = System.getenv("TMPDIR");
                if (tmpDir == null || tmpDir.isEmpty()) {
                    tmpDir = "/tmp";
                }
                if (!tmpDir.endsWith("/")) {
                    LibC.INSTANCE.setenv("TMPDIR", tmpDir + "/", 1);
                }
            }
            builder.setInstallDir(bundleDirectory);
            builder.setProgressHandler(new IProgressHandler() {
                @Override
                public void handleProgress(EnumProgress state, float percent) {}
            });

            CefSettings settings = builder.getCefSettings();

            settings.background_color = settings.new ColorType(255, 0, 0, 0);
            settings.windowless_rendering_enabled = ENABLE_OSR;
            settings.log_severity = LogSeverity.LOGSEVERITY_DISABLE;

            builder.setAppHandler(new MavenCefAppHandlerAdapter() {
                @Override
                public void onRegisterCustomSchemes(CefSchemeRegistrar registrar) {
                    registrar.addCustomScheme(
                        "app",
                        true,   // standard
                        false,  // local
                        false,  // display isolated
                        true,   // secure
                        true,   // CORS enabled
                        false,  // CSP bypass
                        true    // fetch enabled?
                    );
                }

                @Override
                public void onContextInitialized() {
                    CefApp.getInstance().registerSchemeHandlerFactory(
                        "app",
                        "",
                        new _SchemeHandlerFactory()
                    );
                }
            });

            builder.build();
        } catch (Throwable t) {
            throw new RuntimeException("Failed to initialize JCEF.", t);
        }
    }

    private static interface LibC extends Library {
        static final LibC INSTANCE = Native.load("c", LibC.class);

        int setenv(String name, String value, int overwrite);

    }

    @SneakyThrows
    public static CefClient createCefClient() {
        return CefApp.getInstance().createClient();
    }

    @SneakyThrows
    public static String loadResourceString(String name) {
        return StreamUtil.toString(loadResource(name), StandardCharsets.UTF_8);
    }

    @SneakyThrows
    public static InputStream loadResource(String name) {
        String fullPath = name;

        InputStream in = SaucerResourceUtil.class.getResourceAsStream(fullPath);
        if (in == null) {
            // Some IDEs mangle the resource location when launching directly. Let's try
            // that as a backup.
            in = SaucerResourceUtil.class.getResourceAsStream("/" + fullPath);
        }
        if (in == null) {
            // Another mangle.
            in = SaucerResourceUtil.class.getResourceAsStream("/resources/" + fullPath);
        }

        assert in != null : "Could not locate internal resource: " + fullPath;

        return in;
    }

}
