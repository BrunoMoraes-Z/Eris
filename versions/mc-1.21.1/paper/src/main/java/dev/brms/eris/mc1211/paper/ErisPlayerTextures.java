// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.destroystokyo.paper.profile.ProfileProperty;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Locale;
import java.util.Objects;
import org.bukkit.profile.PlayerTextures;

/**
 * The textures of a profile: a detached copy of its {@code textures} property, applied with {@code
 * PlayerProfile#setTextures}, as on Paper. Textures a plugin changed are written back unsigned.
 */
final class ErisPlayerTextures implements PlayerTextures {

    private static final String PROPERTY = "textures";
    private static final String HOST = "textures.minecraft.net";

    private URL skin;
    private URL cape;
    private SkinModel model = SkinModel.CLASSIC;
    private long timestamp;

    /** The property these textures were read from, while nothing changed them. */
    private ProfileProperty source;

    ErisPlayerTextures() {}

    ErisPlayerTextures(Iterable<ProfileProperty> properties) {
        for (ProfileProperty property : properties) {
            if (PROPERTY.equals(property.getName())) {
                read(property);
            }
        }
    }

    private void read(ProfileProperty property) {
        source = property;
        try {
            JsonObject json =
                    JsonParser.parseString(
                                    new String(
                                            Base64.getDecoder().decode(property.getValue()),
                                            StandardCharsets.UTF_8))
                            .getAsJsonObject();
            if (json.has("timestamp")) {
                timestamp = json.get("timestamp").getAsLong();
            }
            if (!(json.get("textures") instanceof JsonObject textures)) {
                return;
            }
            if (textures.get("SKIN") instanceof JsonObject texture) {
                skin = url(texture);
                if (texture.get("metadata") instanceof JsonObject metadata
                        && metadata.has("model")
                        && "slim".equalsIgnoreCase(metadata.get("model").getAsString())) {
                    model = SkinModel.SLIM;
                }
            }
            if (textures.get("CAPE") instanceof JsonObject texture) {
                cape = url(texture);
            }
        } catch (RuntimeException invalid) {
            // Not the JSON Mojang sends: no textures to report; the property itself stays.
        }
    }

    private static URL url(JsonObject texture) {
        if (!texture.has("url")) {
            return null;
        }
        try {
            return URI.create(texture.get("url").getAsString()).toURL();
        } catch (MalformedURLException | IllegalArgumentException invalid) {
            return null;
        }
    }

    /** The property these textures stand for, or null when they are empty. */
    ProfileProperty toProperty() {
        if (source != null) {
            return source;
        }
        if (isEmpty()) {
            return null;
        }
        JsonObject textures = new JsonObject();
        if (skin != null) {
            JsonObject texture = textureOf(skin);
            if (model == SkinModel.SLIM) {
                JsonObject metadata = new JsonObject();
                metadata.addProperty("model", model.name().toLowerCase(Locale.ROOT));
                texture.add("metadata", metadata);
            }
            textures.add("SKIN", texture);
        }
        if (cape != null) {
            textures.add("CAPE", textureOf(cape));
        }
        JsonObject result = new JsonObject();
        result.add("textures", textures);
        return new ProfileProperty(
                PROPERTY,
                Base64.getEncoder()
                        .encodeToString(result.toString().getBytes(StandardCharsets.UTF_8)));
    }

    private static JsonObject textureOf(URL url) {
        JsonObject texture = new JsonObject();
        texture.addProperty("url", url.toExternalForm());
        return texture;
    }

    /** Paper accepts only Mojang's texture server: that host, below {@code /texture/}. */
    private static URL checked(URL url) {
        if (url != null && !(HOST.equals(url.getHost()) && url.getPath().startsWith("/texture/"))) {
            throw new IllegalArgumentException("Invalid texture URL: " + url);
        }
        return url;
    }

    private void changed() {
        source = null;
        timestamp = 0;
    }

    @Override
    public boolean isEmpty() {
        return skin == null && cape == null;
    }

    @Override
    public void clear() {
        skin = null;
        cape = null;
        model = SkinModel.CLASSIC;
        changed();
    }

    @Override
    public URL getSkin() {
        return skin;
    }

    @Override
    public void setSkin(URL url) {
        setSkin(url, SkinModel.CLASSIC);
    }

    @Override
    public void setSkin(URL url, SkinModel skinModel) {
        skin = checked(url);
        model = url == null || skinModel == null ? SkinModel.CLASSIC : skinModel;
        changed();
    }

    @Override
    public SkinModel getSkinModel() {
        return model;
    }

    @Override
    public URL getCape() {
        return cape;
    }

    @Override
    public void setCape(URL url) {
        cape = checked(url);
        changed();
    }

    @Override
    public long getTimestamp() {
        return timestamp;
    }

    @Override
    public boolean isSigned() {
        return source != null && source.getSignature() != null;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof ErisPlayerTextures textures
                && Objects.equals(toProperty(), textures.toProperty());
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(toProperty());
    }
}
