package co.casterlabs.caffeinated.bootstrap;

import java.awt.AWTException;
import java.awt.CheckboxMenuItem;
import java.awt.Component;
import java.awt.Frame;
import java.awt.Image;
import java.awt.MenuItem;
import java.awt.PopupMenu;
import java.awt.SystemTray;
import java.awt.TrayIcon;
import java.awt.TrayIcon.MessageType;
import java.awt.event.ActionEvent;
import java.awt.event.ItemEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.URL;
import java.util.Collections;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

import co.casterlabs.caffeinated.app.App;
import co.casterlabs.caffeinated.app.NotificationType;
import co.casterlabs.caffeinated.app.config.AppConfig;
import co.casterlabs.caffeinated.app.ui.AppUI;
import co.casterlabs.caffeinated.window.AppWindow;
import co.casterlabs.commons.platform.OSDistribution;
import co.casterlabs.commons.platform.Platform;
import lombok.NonNull;
import lombok.SneakyThrows;
import xyz.e3ndr.fastloggingframework.logging.FastLogger;
import xyz.e3ndr.fastloggingframework.logging.LogLevel;

public class TrayHandler {
    private static CheckboxMenuItem showCheckbox;
    private static SystemTray tray;

    private static Image lastImage;
    private static TrayIcon icon;

    @SneakyThrows
    public static boolean tryCreateTray() {
        if (tray != null) {
            throw new IllegalStateException("Tray handler is already initialized.");
        }

        if (System.getProperty("caffeinated.tray.enabled", "true").equalsIgnoreCase("false")) {
            return false;
        }

        if ((Platform.osDistribution == OSDistribution.MACOS) || !SystemTray.isSupported()) {
            // Note that calling SystemTray will cause an AWT thread lock on macOS. So we
            // always need to be diligent and check for platform for compat.
            return false;
        }

        // Need to do this somewhere, here is good.
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) {}

        tray = SystemTray.getSystemTray();
        PopupMenu popup = new PopupMenu();

        // Create the popup menu components
        showCheckbox = new CheckboxMenuItem("Show");
        MenuItem itemExit = new MenuItem("Exit");
        MenuItem itemDevTools = new MenuItem("Open DevTools");

        showCheckbox.setState(false);

        // Add components to popup menu
        popup.add(showCheckbox);
        popup.add(itemDevTools);
        popup.addSeparator();
        popup.add(itemExit);

        showCheckbox.addItemListener((ItemEvent e) -> {
            if (AppWindow.INSTANCE.isVisible()) {
                AppWindow.INSTANCE.hide();
                if (Platform.osDistribution != OSDistribution.LINUX) {
                    // The browser is kept alive on Linux (see _JcefAppWindow#hide), and
                    // that page doesn't exist, which would break the UI for the next show.
                    AppUI.navigate("/blank");
                }
                updateShowCheckbox(false);
            } else {
                AppUI.navigate("/");
                AppWindow.INSTANCE.show();
                updateShowCheckbox(true);
            }
        });

        itemDevTools.addActionListener((ActionEvent e) -> {
            AppWindow.INSTANCE.openDevTools();
        });

        itemExit.addActionListener((ActionEvent e) -> {
            Bootstrap.shutdown();
        });

        // Setup the tray icon.
        URL resource;
        if (App.isDev) {
            resource = new File("./src/main/resources/assets/logo/hardhat.png").toURI().toURL();
        } else {
            String path = "assets/logo/casterlabs.png";
            resource = AppUI.class.getClassLoader().getResource(path);
        }

        icon = new TrayIcon(ImageIO.read(resource));

        icon.setImageAutoSize(true);
        icon.setPopupMenu(popup);

        icon.addMouseListener(new MouseListener() {

            @Override
            public void mouseClicked(MouseEvent e) {}

            @Override
            public void mousePressed(MouseEvent e) {}

            @Override
            public void mouseReleased(MouseEvent e) {
                if (e.getButton() == MouseEvent.BUTTON1) {
                    if (!AppWindow.INSTANCE.isVisible()) {
                        AppUI.navigate("/");
                        AppWindow.INSTANCE.show();
                        updateShowCheckbox(true);
                    }
                }
            }

            @Override
            public void mouseEntered(MouseEvent e) {}

            @Override
            public void mouseExited(MouseEvent e) {}
        });

        try {
            tray.add(icon);
        } catch (AWTException e) {}

        if (Platform.osDistribution == OSDistribution.LINUX) {
            selectButtonEventsOnEmbeddedFrame();
        }

        return true;
    }

    /**
     * Desktops without a native XEmbed tray (e.g. KDE Plasma) proxy our icon and
     * replay clicks as synthetic events to the icon's top-level window. AWT only
     * selects button events on the canvas inside of it, so the X server just drops
     * them and the icon is dead. So we select them on that window as well, AWT
     * already knows what to do with them once they arrive.
     */
    private static void selectButtonEventsOnEmbeddedFrame() {
        try {
            Field peerField = TrayIcon.class.getDeclaredField("peer");
            peerField.setAccessible(true);
            Object peer = peerField.get(icon);

            Field frameField = peer.getClass().getDeclaredField("eframe");
            frameField.setAccessible(true);
            Frame frame = (Frame) frameField.get(peer);

            // The window itself doesn't select button events, so the X server would
            // just drop them. Mask is StructureNotify (already selected) + ButtonPress +
            // ButtonRelease.
            Field framePeerField = Component.class.getDeclaredField("peer");
            framePeerField.setAccessible(true);
            Object framePeer = framePeerField.get(frame);
            long window = (long) framePeer.getClass().getMethod("getWindow").invoke(framePeer);
            long display = (long) Class.forName("sun.awt.X11.XToolkit").getMethod("getDisplay").invoke(null);

            Method selectInput = Class.forName("sun.awt.X11.XlibWrapper").getDeclaredMethod("XSelectInput", long.class, long.class, long.class);
            selectInput.setAccessible(true);

            Class<?> sunToolkit = Class.forName("sun.awt.SunToolkit");
            sunToolkit.getMethod("awtLock").invoke(null);
            try {
                selectInput.invoke(null, display, window, (1L << 17) | (1L << 2) | (1L << 3));
            } finally {
                sunToolkit.getMethod("awtUnlock").invoke(null);
            }
        } catch (Throwable t) {
            FastLogger.logStatic(LogLevel.WARNING, "Failed to select button events on embedded tray frame.\n%s", t);
        }
    }

    public static void updateShowCheckbox(boolean newState) {
        if (tray == null) return;

        if (showCheckbox != null) {
            showCheckbox.setState(newState);

            if (!newState && AppConfig.canDoOneTimeEvent("caffeinated.instance.closed_to_tray")) {
                App.notify("co.casterlabs.caffeinated.app.minimized_to_tray", Collections.emptyMap(), NotificationType.INFO);
            }
        }
    }

    public static void changeTrayIcon(Image newImage) {
        if (tray == null) return;

        if (lastImage != null) {
            lastImage.flush();
        }

        icon.setImage(newImage);
    }

    public static void notify(@NonNull String message, @NonNull MessageType type) {
        if (icon == null) {
            throw new IllegalStateException();
        }

        icon.displayMessage("Casterlabs Caffeinated", message, type);
    }

    public static void destroy() {
        if (tray != null) {
            SwingUtilities.invokeLater(() -> {
                tray.remove(icon);
            });
        }
    }

}
