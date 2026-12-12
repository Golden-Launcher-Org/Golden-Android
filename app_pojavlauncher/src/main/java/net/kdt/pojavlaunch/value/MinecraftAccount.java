package net.kdt.pojavlaunch.value;


import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.util.Log;

import net.kdt.pojavlaunch.*;
import net.kdt.pojavlaunch.utils.FileUtils;

import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import com.google.gson.*;
import android.graphics.Bitmap;
import android.util.Base64;

import androidx.annotation.Keep;
import androidx.annotation.Nullable;

import org.apache.commons.io.IOUtils;

@SuppressWarnings("IOStreamConstructor")
@Keep
public class MinecraftAccount {
    public String accessToken = "0"; // access token
    public String clientToken = "0"; // clientID: refresh and invalidate
    public String profileId = "00000000-0000-0000-0000-000000000000"; // profile UUID, for obtaining skin
    public String username = "Steve";
    public String selectedVersion = "1.7.10";
    public boolean isMicrosoft = false;
    public String authType;
    public String accountKey;
    public String msaRefreshToken = "0";
    public String elyByRefreshToken = "0";
    public String xuid;
    public long expiresAt;
    public String skinFaceBase64;
    private Bitmap mFaceCache;
    
    void updateSkinFace(String uuid) {
        try {
            File skinFile = getSkinFaceFile(getAccountKey());
            Tools.downloadFile("https://mc-heads.net/head/" + uuid + "/100", skinFile.getAbsolutePath());
            mFaceCache = null;
            Log.i("SkinLoader", "Update skin face success");
        } catch (IOException e) {
            // Skin refresh limit, no internet connection, etc...
            // Simply ignore updating skin face
            Log.w("SkinLoader", "Could not update skin face", e);
        }
    }

    public boolean isLocal(){
        return false;
    }

    public boolean isDemo(){
        return false;
    }
    
    public void updateSkinFace() {
        updateSkinFace(profileId);
    }

    public boolean isElyBy() {
        return "elyby".equals(authType);
    }

    public String getAccountKey() {
        return accountKey == null || accountKey.isEmpty() ? username : accountKey;
    }

    public void updateElyBySkinFace() {
        HttpURLConnection connection = null;
        try {
            String encodedUsername = URLEncoder.encode(username, StandardCharsets.UTF_8.name());
            connection = (HttpURLConnection) new URL(
                    "http://skinsystem.ely.by/skins/" + encodedUsername + ".png").openConnection();
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(15000);
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) {
                throw new IOException("Skin server returned HTTP " + connection.getResponseCode());
            }

            Bitmap skin = BitmapFactory.decodeStream(connection.getInputStream());
            if (skin == null || skin.getWidth() < 64 || skin.getHeight() < 32) {
                throw new IOException("Skin image has invalid dimensions");
            }
            int scale = skin.getWidth() / 64;
            if (scale < 1 || skin.getWidth() % 64 != 0 || skin.getHeight() < 32 * scale) {
                throw new IOException("Skin image has unsupported dimensions");
            }

            Bitmap face = Bitmap.createBitmap(skin, 8 * scale, 8 * scale, 8 * scale, 8 * scale);
            if (skin.getHeight() >= 64 * scale) {
                Bitmap hat = Bitmap.createBitmap(skin, 40 * scale, 8 * scale, 8 * scale, 8 * scale);
                new Canvas(face).drawBitmap(hat, 0, 0, null);
                hat.recycle();
            }

            File skinFile = getSkinFaceFile(getAccountKey());
            try (FileOutputStream output = new FileOutputStream(skinFile)) {
                if (!face.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                    throw new IOException("Unable to encode skin face");
                }
            }
            mFaceCache = null;
            face.recycle();
            skin.recycle();
        } catch (IOException e) {
            Log.w("SkinLoader", "Could not update Ely.by skin face", e);
        } finally {
            if (connection != null) connection.disconnect();
        }
    }
    
    public String save(String outPath) throws IOException {
        Tools.write(outPath, Tools.GLOBAL_GSON.toJson(this));
        return username;
    }
    
    public String save() throws IOException {
        if (accountKey == null || accountKey.isEmpty()) accountKey = username;
        return save(Tools.DIR_ACCOUNT_NEW + "/" + accountKey + ".json");
    }
    
    public static MinecraftAccount parse(String content) throws JsonSyntaxException {
        return Tools.GLOBAL_GSON.fromJson(content, MinecraftAccount.class);
    }
    @Nullable
    public static MinecraftAccount load(String name) {
        if(!accountExists(name)) return null;
        try {
            MinecraftAccount acc = parse(Tools.read(Tools.DIR_ACCOUNT_NEW + "/" + name + ".json"));
            if (acc.accessToken == null) {
                acc.accessToken = "0";
            }
            if (acc.clientToken == null) {
                acc.clientToken = "0";
            }
            if (acc.profileId == null) {
                acc.profileId = "00000000-0000-0000-0000-000000000000";
            }
            if (acc.username == null) {
                acc.username = "0";
            }
            if (acc.selectedVersion == null) {
                acc.selectedVersion = "1.7.10";
            }
            if (acc.msaRefreshToken == null) {
                acc.msaRefreshToken = "0";
            }
            if (acc.elyByRefreshToken == null) {
                acc.elyByRefreshToken = "0";
            }
            if (acc.accountKey == null || acc.accountKey.isEmpty()) {
                acc.accountKey = name;
            }
            return acc;
        } catch(NullPointerException | IOException | JsonSyntaxException e) {
            Log.e(MinecraftAccount.class.getName(), "Caught an exception while loading the profile",e);
            return null;
        }
    }

    public Bitmap getSkinFace(){
        if(isLocal()) return null;

        File skinFaceFile = getSkinFaceFile(getAccountKey());
        if (!skinFaceFile.exists()) {
            // Legacy version, storing the head inside the json as base 64
            if(skinFaceBase64 == null) return null;
            byte[] faceIconBytes = Base64.decode(skinFaceBase64, Base64.DEFAULT);
            return BitmapFactory.decodeByteArray(faceIconBytes, 0, faceIconBytes.length);
        } else {
            if(mFaceCache == null) {
                mFaceCache = BitmapFactory.decodeFile(skinFaceFile.getAbsolutePath());
            }
        }

        return mFaceCache;
    }

    public static Bitmap getSkinFace(String username) {
        return BitmapFactory.decodeFile(getSkinFaceFile(username).getAbsolutePath());
    }

    private static File getSkinFaceFile(String username) {
        return new File(Tools.DIR_CACHE, username + ".png");
    }

    private static boolean accountExists(String username){
        return new File(Tools.DIR_ACCOUNT_NEW + "/" + username + ".json").exists();
    }
}
