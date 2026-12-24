package dev.fieldlab.bdstudio;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.GZIPInputStream;

/** Safe BDStudio decoder: plain JSON or base64(GZIP(JSON)), with decompression and node limits. */
public final class BDStudioReader {
    public record Limits(int maxEncodedBytes, int maxJsonBytes, int maxNodes, int maxDepth) {
        public Limits { if (maxEncodedBytes < 1 || maxJsonBytes < 1 || maxNodes < 1 || maxDepth < 1) throw new IllegalArgumentException("limits must be positive"); }
        public static Limits defaults() { return new Limits(16_000_000, 32_000_000, 100_000, 128); }
    }
    private final Limits limits;
    public BDStudioReader() { this(Limits.defaults()); }
    public BDStudioReader(Limits limits) { this.limits = Objects.requireNonNull(limits); }
    public BDStudioDocument read(Path file) throws IOException { long size=Files.size(file); if(size<1 || size>limits.maxEncodedBytes()) throw new IOException("Input size is empty or exceeds limit"); return read(Files.readAllBytes(file)); }
    public BDStudioDocument read(byte[] input) throws IOException {
        if (input.length == 0 || input.length > limits.maxEncodedBytes()) throw new IOException("Input size is empty or exceeds limit");
        String raw = new String(input, StandardCharsets.UTF_8).trim();
        byte[] json;
        if (raw.startsWith("{") || raw.startsWith("[")) json = input;
        else {
            try { json = Base64.getMimeDecoder().decode(raw); }
            catch (IllegalArgumentException e) { throw new IOException("File is neither JSON nor valid base64", e); }
            if (json.length >= 2 && (json[0] & 255) == 0x1f && (json[1] & 255) == 0x8b) json = gunzip(json);
        }
        if (json.length > limits.maxJsonBytes()) throw new IOException("Decoded JSON exceeds limit");
        try { return parse(JsonParser.parseString(new String(json, StandardCharsets.UTF_8))); }
        catch (RuntimeException e) { throw new IOException("Invalid BDStudio JSON: " + e.getMessage(), e); }
    }
    private byte[] gunzip(byte[] data) throws IOException {
        try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(data)); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192]; int n;
            while ((n = in.read(buf)) != -1) { if (out.size() + n > limits.maxJsonBytes()) throw new IOException("GZIP output exceeds limit"); out.write(buf, 0, n); }
            return out.toByteArray();
        }
    }
    private BDStudioDocument parse(JsonElement root) {
        JsonArray arr = root.isJsonArray() ? root.getAsJsonArray() : root.getAsJsonObject().getAsJsonArray("root");
        if (arr == null) throw new IllegalArgumentException("expected array or object with root array");
        Counter count = new Counter(); List<BDStudioDocument.Node> nodes = new ArrayList<>();
        for (JsonElement e : arr) if (e.isJsonObject()) nodes.add(node(e.getAsJsonObject(), 0, count));
        return new BDStudioDocument(nodes);
    }
    private BDStudioDocument.Node node(JsonObject o, int depth, Counter c) {
        if (depth > limits.maxDepth() || ++c.value > limits.maxNodes()) throw new IllegalArgumentException("structure exceeds node/depth limit");
        boolean collection = o.has("children") && !o.has("isBlockDisplay");
        float[] m = matrix(o.get("transforms"));
        if (collection) {
            List<BDStudioDocument.Node> children = new ArrayList<>();
            if (o.get("children").isJsonArray()) for (JsonElement ch : o.getAsJsonArray("children")) if (ch.isJsonObject()) children.add(node(ch.getAsJsonObject(), depth + 1, c));
            return new BDStudioDocument.Node(true, false, "", "", "#FFFFFF", 1f, m, children);
        }
        boolean block = o.has("isBlockDisplay") && o.get("isBlockDisplay").getAsBoolean();
        String name = str(o, "name", ""); String color="#FFFFFF"; float alpha=1f;
        if (o.has("options") && o.get("options").isJsonObject()) { JsonObject opt=o.getAsJsonObject("options"); color=str(opt,"color",color); alpha=num(opt,"alpha",alpha); }
        return new BDStudioDocument.Node(false, block, name, block ? "" : name, color, alpha, m, List.of());
    }
    private float[] matrix(JsonElement e) {
        if (e == null || !e.isJsonArray() || e.getAsJsonArray().size()!=16) throw new IllegalArgumentException("each node needs a 16-value transforms array");
        float[] m=new float[16]; for(int i=0;i<16;i++){ m[i]=e.getAsJsonArray().get(i).getAsFloat(); if(!Float.isFinite(m[i])) throw new IllegalArgumentException("non-finite transform"); } return m;
    }
    private static String str(JsonObject o,String k,String d){return o.has(k)&&o.get(k).isJsonPrimitive()?o.get(k).getAsString():d;}
    private static float num(JsonObject o,String k,float d){try{return o.has(k)?o.get(k).getAsFloat():d;}catch(RuntimeException e){return d;}}
    private static final class Counter { int value; }
}
