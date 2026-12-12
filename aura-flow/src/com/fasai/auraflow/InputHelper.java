package com.fasai.auraflow;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Runs as the adb shell user (which may read /dev/input; normal apps may not) and streams every
 * key/button event to FlowService over localhost. Android XR hides key events from accessibility
 * services, so this is how XR Flow gets the glasses/puck buttons and trackpad finger counts.
 *
 * Started by start-helper.sh:
 *   CLASSPATH=<apk> app_process /system/bin com.fasai.auraflow.InputHelper
 *
 * Each event is one line: "<device name>\t<code>\t<value>"  (value 1 = down, 0 = up, 2 = repeat)
 */
public class InputHelper {
    static final int PORT = 47100;
    static final int EV_KEY = 1;
    static final List<OutputStream> clients = new CopyOnWriteArrayList<>();

    public static void main(String[] args) throws Exception {
        File[] devices = new File("/dev/input").listFiles((d, n) -> n.startsWith("event"));
        if (devices != null) {
            for (File dev : devices) {
                String name = deviceName(dev.getName());
                Thread t = new Thread(() -> readDevice(dev, name), "read-" + dev.getName());
                t.setDaemon(true);
                t.start();
            }
        }
        try (ServerSocket server = new ServerSocket(PORT, 4, InetAddress.getByName("127.0.0.1"))) {
            System.out.println("InputHelper listening on " + PORT);
            while (true) {
                Socket s = server.accept();
                s.setTcpNoDelay(true);
                clients.add(s.getOutputStream());
            }
        }
    }

    static String deviceName(String event) {
        try {
            return new String(Files.readAllBytes(new File("/sys/class/input/" + event + "/device/name").toPath()),
                    StandardCharsets.UTF_8).trim();
        } catch (IOException e) {
            return event;
        }
    }

    // struct input_event on arm64: timeval (16 bytes), u16 type, u16 code, s32 value.
    static void readDevice(File dev, String name) {
        byte[] buf = new byte[24];
        try (DataInputStream in = new DataInputStream(new FileInputStream(dev))) {
            while (true) {
                in.readFully(buf);
                ByteBuffer b = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN);
                int type = b.getShort(16) & 0xffff, code = b.getShort(18) & 0xffff, value = b.getInt(20);
                if (type == EV_KEY) broadcast(name + "\t" + code + "\t" + value + "\n");
            }
        } catch (IOException e) {
            System.err.println("stopped reading " + dev + ": " + e.getMessage());
        }
    }

    static void broadcast(String line) {
        byte[] bytes = line.getBytes(StandardCharsets.UTF_8);
        for (OutputStream out : clients) {
            try { out.write(bytes); out.flush(); } catch (IOException e) { clients.remove(out); }
        }
    }
}
