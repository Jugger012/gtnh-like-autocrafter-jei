package com.gtnhautocrafter.jei;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.gtnhautocrafter.GtnhAutoCrafterMod;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fml.loading.FMLPaths;

import javax.annotation.Nullable;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * Persistent client-side store for GTNH-style "hearted" default autocraft recipes in JEI.
 *
 * <p>Since JEI does not have EMI's built-in "default recipe per item" system, this stores
 * user-selected favorite recipes (toggled with {@code Shift + H} or clicking the ♥ badge in JEI)
 * at {@code config/gtnhautocrafterjei-favorites.json}.
 */
public final class FavoriteRecipeStore {

    public record SavedRecipeRef(ResourceLocation categoryUid, ResourceLocation recipeId) {
    }

    private static final FavoriteRecipeStore INSTANCE = new FavoriteRecipeStore();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Map<String, SavedRecipeRef> byItemId = new HashMap<>();
    private boolean loaded = false;

    private FavoriteRecipeStore() {
    }

    public static FavoriteRecipeStore getInstance() {
        return INSTANCE;
    }

    public synchronized void load() {
        Path file = getStorePath();
        byItemId.clear();
        loaded = true;
        if (!Files.exists(file)) {
            return;
        }
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            JsonObject root = GSON.fromJson(reader, JsonObject.class);
            if (root != null && root.has("favorites") && root.get("favorites").isJsonObject()) {
                JsonObject favs = root.getAsJsonObject("favorites");
                for (Map.Entry<String, JsonElement> entry : favs.entrySet()) {
                    if (entry.getValue().isJsonObject()) {
                        JsonObject obj = entry.getValue().getAsJsonObject();
                        if (obj.has("category") && obj.has("recipe")) {
                            ResourceLocation cat = ResourceLocation.tryParse(obj.get("category").getAsString());
                            ResourceLocation rec = ResourceLocation.tryParse(obj.get("recipe").getAsString());
                            if (cat != null && rec != null) {
                                byItemId.put(entry.getKey(), new SavedRecipeRef(cat, rec));
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
            GtnhAutoCrafterMod.LOGGER.warn("Failed to read hearted JEI recipes from {}", file, e);
        }
    }

    public synchronized void save() {
        Path file = getStorePath();
        JsonObject root = new JsonObject();
        JsonObject favs = new JsonObject();
        for (Map.Entry<String, SavedRecipeRef> entry : byItemId.entrySet()) {
            JsonObject obj = new JsonObject();
            obj.addProperty("category", entry.getValue().categoryUid().toString());
            obj.addProperty("recipe", entry.getValue().recipeId().toString());
            favs.add(entry.getKey(), obj);
        }
        root.add("favorites", favs);

        try {
            Files.createDirectories(file.getParent());
            try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
                GSON.toJson(root, writer);
            }
        } catch (IOException e) {
            GtnhAutoCrafterMod.LOGGER.warn("Failed to save hearted JEI recipes to {}", file, e);
        }
    }

    /**
     * Toggles whether {@code node} is the hearted default recipe for its primary output item.
     *
     * @return true if newly hearted, false if unhearted (or unable to heart)
     */
    public synchronized boolean toggleFavorite(JeiRecipeNode<?> node) {
        ensureLoaded();
        if (node == null || node.getRegistryName() == null || node.getPrimaryOutput().isEmpty()) {
            return false;
        }
        String key = itemKey(node.getPrimaryOutput());
        ResourceLocation catUid = node.getCategory().getRecipeType().getUid();
        ResourceLocation recId = node.getRegistryName();

        SavedRecipeRef existing = byItemId.get(key);
        if (existing != null && existing.categoryUid().equals(catUid) && existing.recipeId().equals(recId)) {
            byItemId.remove(key);
            save();
            return false;
        }

        byItemId.put(key, new SavedRecipeRef(catUid, recId));
        save();
        return true;
    }

    public synchronized boolean isFavorite(ResourceLocation categoryUid, @Nullable ResourceLocation recipeId, ItemStack output) {
        ensureLoaded();
        if (categoryUid == null || recipeId == null || output == null || output.isEmpty()) {
            return false;
        }
        SavedRecipeRef ref = byItemId.get(itemKey(output));
        return ref != null && ref.categoryUid().equals(categoryUid) && ref.recipeId().equals(recipeId);
    }

    @Nullable
    public synchronized SavedRecipeRef getFavorite(ItemStack output) {
        ensureLoaded();
        if (output == null || output.isEmpty()) {
            return null;
        }
        return byItemId.get(itemKey(output));
    }

    private void ensureLoaded() {
        if (!loaded) {
            load();
        }
    }

    public static String itemKey(ItemStack stack) {
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return id.toString();
    }

    private static Path getStorePath() {
        return FMLPaths.CONFIGDIR.get().resolve("gtnhautocrafterjei-favorites.json");
    }
}
