package co.casterlabs.caffeinated.bootstrap.impl.linux.common;

import java.awt.Toolkit;
import java.awt.Window;

import co.casterlabs.caffeinated.app.music_integration.MusicImpl;
import co.casterlabs.caffeinated.bootstrap.impl.NativeBootstrap;
import xyz.e3ndr.reflectionlib.ReflectionLib;

public class LinuxBootstrap implements NativeBootstrap {

    @Override
    public void init() throws Exception {
        try {
            // AWT derives the X11 WM_CLASS from the main class, which gives us
            // "co-casterlabs-caffeinated-bootstrap-Bootstrap". Desktops use WM_CLASS
            // to name/group windows and to match them to a .desktop launcher.
            ReflectionLib.setStaticValue(Toolkit.getDefaultToolkit().getClass(), "awtAppClassName", "Casterlabs-Caffeinated");
        } catch (Throwable ignored) {} // Not fatal, we just keep the ugly name.

        if (LinuxSystemPlaybackMusicProvider.isPlayerCtlInstalled()) {
            ReflectionLib.setStaticValue(MusicImpl.class, "systemPlaybackMusicProvider", new LinuxSystemPlaybackMusicProvider());
        }
    }

    @Override
    public void setDarkAppearance(Window window, boolean dark) {}

}
