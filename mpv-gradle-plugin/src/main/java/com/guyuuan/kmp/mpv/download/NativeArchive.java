package com.guyuuan.kmp.mpv.download;

import org.gradle.api.DefaultTask;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLConnection;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Properties;

import static java.nio.file.StandardCopyOption.*;

@DisableCachingByDefault(because = "Shares verified downloads across builds by SHA-256")
public abstract class NativeArchive extends DefaultTask {
    @Input public abstract Property<String> getAsset();
    @Input public abstract Property<String> getBaseUrl();
    @Input public abstract Property<String> getVersion();
    @Input public abstract Property<String> getChecksum();
    @Internal public abstract Property<Boolean> getOffline();
    @Internal public abstract DirectoryProperty getCacheRoot();
    @OutputFile public abstract RegularFileProperty getArchive();

    public NativeArchive() throws IOException {
        Properties pins = new Properties();
        try (InputStream in = NativeArchive.class.getResourceAsStream("/mpv-native.properties")) {
            if (in == null) throw new IOException("Missing mpv-native.properties");
            pins.load(in);
        }
        getVersion().set(pins.getProperty("version"));
        getChecksum().set(getAsset().map(name -> {
            String hash = pins.getProperty(name + ".zip");
            if (hash == null || !hash.matches("[a-f0-9]{64}")) {
                throw new IllegalArgumentException("No pinned native archive for " + name
                    + " in v" + pins.getProperty("version") + ". Configure a local native directory override.");
            }
            return hash;
        }));
        getBaseUrl().convention(getProject().getProviders().gradleProperty("mpvKmp.nativeBaseUrl")
            .orElse("https://github.com/guyuuan/mpv_kmp_native/releases/download"));
        getOffline().set(getProject().getGradle().getStartParameter().isOffline());
        getCacheRoot().fileValue(getProject().getGradle().getGradleUserHomeDir());
        getArchive().convention(getProject().getLayout().getBuildDirectory()
            .file("mpvKmp/downloads/" + getName() + ".zip"));
    }

    static boolean matches(Path file, String expected) throws IOException {
        if (!Files.isRegularFile(file)) return false;
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream input = new DigestInputStream(Files.newInputStream(file), digest)) {
                input.transferTo(java.io.OutputStream.nullOutputStream());
            }
            return HexFormat.of().formatHex(digest.digest()).equals(expected);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @TaskAction public void download() throws IOException {
        String hash = getChecksum().get();
        Path output = getArchive().get().getAsFile().toPath();
        if (matches(output, hash)) return;
        Path cache = getCacheRoot().get().getAsFile().toPath().resolve("caches/mpv-kmp/" + hash + ".zip");
        if (!matches(cache, hash)) {
            String url = getBaseUrl().get().replaceAll("/+$", "") + "/v" + getVersion().get()
                + "/" + getAsset().get() + ".zip";
            if (getOffline().get()) throw new IOException("Native archive unavailable offline: " + url);
            Files.createDirectories(cache.getParent());
            Path temp = Files.createTempFile(cache.getParent(), hash, ".part");
            try {
                URLConnection connection = URI.create(url).toURL().openConnection();
                connection.setConnectTimeout(30000);
                connection.setReadTimeout(120000);
                try (InputStream in = connection.getInputStream()) {
                    Files.copy(in, temp, REPLACE_EXISTING);
                }
                if (!matches(temp, hash)) throw new IOException("SHA-256 mismatch for " + url);
                Files.move(temp, cache, ATOMIC_MOVE, REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(temp);
            }
        }
        Files.createDirectories(output.getParent());
        Files.copy(cache, output, REPLACE_EXISTING);
    }
}
