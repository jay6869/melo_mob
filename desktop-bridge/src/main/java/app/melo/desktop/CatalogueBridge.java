package app.melo.desktop;

import org.json.*;
import org.schabi.newpipe.extractor.*;
import org.schabi.newpipe.extractor.downloader.*;
import org.schabi.newpipe.extractor.localization.*;
import org.schabi.newpipe.extractor.stream.*;
import org.schabi.newpipe.extractor.playlist.*;
import org.schabi.newpipe.extractor.channel.*;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

/** A long-lived, line-delimited catalogue worker. No audio bytes pass through this process. */
public final class CatalogueBridge {
    static final String AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36";
    static final StreamingService SERVICE = ServiceList.YouTube;
    record Cached(StreamInfo info, long at) {}
    record Cursor(String query, String filter, Page page, boolean playlist, long at) {}
    static final Map<String,Cached> sources = Collections.synchronizedMap(new LinkedHashMap<>());
    static final Map<String,Cursor> cursors = Collections.synchronizedMap(new LinkedHashMap<>());
    static final ExecutorService workers = Executors.newFixedThreadPool(2);
    static final PrintWriter output = new PrintWriter(new OutputStreamWriter(System.out, StandardCharsets.UTF_8), true);

    public static void main(String[] args) throws Exception {
        NewPipe.init(new Transport(), new Localization("en", "GB"), new ContentCountry("GB"));
        try (var input = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = input.readLine()) != null) {
                if (line.length() > 65536) continue;
                try {
                    JSONObject request = new JSONObject(line);
                    workers.submit(() -> {
                        JSONObject result = new JSONObject().put("id", request.optLong("id"));
                        try { result.put("result", handle(request)); }
                        catch (Exception error) { result.put("error", friendly(error)); }
                        synchronized (output) { output.println(result); }
                    });
                } catch (Exception ignored) { /* A malformed request must not terminate the worker. */ }
            }
        } finally { workers.shutdownNow(); }
    }

    static Object handle(JSONObject request) throws Exception {
        String action = request.getString("action");
        String query = request.optString("query").trim();
        if (query.length() > 500) throw new IOException("Search is too long");
        return switch (action) {
            case "ping" -> new JSONObject().put("ready", true);
            case "suggest" -> new JSONArray(SERVICE.getSuggestionExtractor().suggestionList(query).stream().limit(6).toList());
            case "search" -> search(query, request.optString("filter", "music_songs"), request.optString("cursor"));
            case "playlist" -> playlist(validUrl(request.getString("url")), request.optString("cursor"));
            case "resolve" -> resolve(validUrl(request.getString("url")), request.optBoolean("fresh"), request.optBoolean("high", true));
            case "radio" -> radio(validUrl(request.getString("url")));
            case "artist" -> artist(validUrl(request.getString("url")));
            default -> throw new IOException("Unknown catalogue action");
        };
    }

    static JSONObject search(String query, String filter, String token) throws Exception {
        if (!Set.of("music_songs", "music_videos", "music_albums", "music_playlists", "music_artists").contains(filter)) throw new IOException("Invalid search filter");
        if (token.isEmpty() && query.startsWith("https://") && (query.contains("/watch?") || query.contains("youtu.be/")))
            return new JSONObject().put("items", new JSONArray().put(track(source(validUrl(query), false))));
        var extractor = SERVICE.getSearchExtractor(query, List.of(filter), "");
        ListExtractor.InfoItemsPage<? extends InfoItem> page;
        String suggestion = "";
        if (token.isEmpty()) {
            extractor.fetchPage(); page = extractor.getInitialPage();
            try { suggestion = extractor.getSearchSuggestion(); } catch (Exception ignored) {}
        } else {
            Cursor cursor = cursor(token);
            if (!cursor.query.equals(query) || !cursor.filter.equals(filter)) throw new IOException("Search changed. Search again.");
            page = extractor.getPage(cursor.page);
        }
        return page(page.getItems(), next(query, filter, page.getNextPage(), false), filter.equals("music_albums")).put("suggestion", suggestion);
    }

    static JSONObject playlist(String url, String token) throws Exception {
        if (token.isEmpty()) {
            var info = PlaylistInfo.getInfo(SERVICE, url);
            return page(info.getRelatedItems(), next(url, "", info.getNextPage(), true), false);
        }
        Cursor cursor = cursor(token);
        if (!cursor.playlist || !cursor.query.equals(url)) throw new IOException("Collection changed. Open it again.");
        var page = PlaylistInfo.getMoreItems(SERVICE, url, cursor.page);
        return page(page.getItems(), next(url, "", page.getNextPage(), true), false);
    }

    static JSONObject radio(String url) throws Exception {
        String id = SERVICE.getStreamLHFactory().getId(url);
        try { return page(PlaylistInfo.getInfo(SERVICE, "https://music.youtube.com/watch?v=" + id + "&list=RDAMVM" + id).getRelatedItems(), "", false); }
        catch (Exception ignored) { return page(source(url, false).getRelatedItems(), "", false); }
    }

    static JSONObject artist(String url) throws Exception {
        var info = ChannelInfo.getInfo(SERVICE, url);
        return new JSONObject().put("id", info.getUrl()).put("url", info.getUrl()).put("title", info.getName().replace(" - Topic", ""))
            .put("artist", info.getName()).put("kind", "artist").put("artwork", image(info.getAvatars())).put("description", info.getDescription());
    }

    static StreamInfo source(String url, boolean fresh) throws Exception {
        var cached = sources.get(url);
        if (!fresh && cached != null && System.currentTimeMillis() - cached.at < 600_000) return cached.info;
        var info = StreamInfo.getInfo(SERVICE, url);
        synchronized (sources) {
            if (sources.size() >= 40) sources.remove(sources.keySet().iterator().next());
            sources.put(url, new Cached(info, System.currentTimeMillis()));
        }
        return info;
    }

    static JSONObject resolve(String url, boolean fresh, boolean high) throws Exception {
        var info = source(url, fresh);
        var streams = info.getAudioStreams().stream().filter(s -> s.isUrl() && s.getDeliveryMethod() == DeliveryMethod.PROGRESSIVE_HTTP).toList();
        var originals = streams.stream().filter(s -> s.getAudioTrackType() == null || !Set.of("DUBBED", "DESCRIPTIVE").contains(s.getAudioTrackType().name())).toList();
        if (!originals.isEmpty()) streams = originals;
        if (!high) { var balanced = streams.stream().filter(s -> s.getAverageBitrate() >= 48 && s.getAverageBitrate() <= 160).toList(); if (!balanced.isEmpty()) streams = balanced; }
        var selected = streams.stream().max(Comparator.comparingInt(AudioStream::getAverageBitrate)).orElseThrow(() -> new IOException("No downloadable audio is available"));
        var format = selected.getFormat();
        return new JSONObject().put("url", selected.getContent()).put("extension", format == null ? "audio" : format.getSuffix())
            .put("mime", format == null ? "application/octet-stream" : format.getMimeType())
            .put("quality", (format == null ? "Audio" : format.getName()) + " · " + selected.getAverageBitrate() + " kbps")
            .put("formatKey", selected.getId() + ":" + selected.getFormatId() + ":" + selected.getAudioTrackId())
            .put("track", track(info));
    }

    static JSONObject track(StreamInfo info) {
        return new JSONObject().put("id", info.getUrl()).put("url", info.getUrl()).put("title", info.getName()).put("artist", info.getUploaderName())
            .put("artwork", image(info.getThumbnails())).put("seconds", info.getDuration()).put("kind", "song");
    }
    static JSONObject track(InfoItem item, boolean album) {
        JSONObject value = new JSONObject().put("id", item.getUrl()).put("url", item.getUrl()).put("title", item.getName()).put("artwork", image(item.getThumbnails()));
        if (item instanceof StreamInfoItem song) return value.put("artist", song.getUploaderName()).put("seconds", song.getDuration()).put("kind", "song");
        if (item instanceof PlaylistInfoItem list) return value.put("artist", list.getUploaderName()).put("kind", album ? "album" : "playlist");
        if (item instanceof ChannelInfoItem) return value.put("artist", item.getName()).put("kind", "artist");
        return null;
    }
    static JSONObject page(List<? extends InfoItem> items, String cursor, boolean album) {
        JSONArray result = new JSONArray();
        if (items != null) for (var item : items) { var value = track(item, album); if (value != null) result.put(value); }
        return new JSONObject().put("items", result).put("cursor", cursor);
    }
    static String image(List<Image> images) {
        return images == null ? "" : images.stream().max(Comparator.comparingLong(i -> (long)Math.max(0, i.getWidth()) * Math.max(0, i.getHeight()))).map(Image::getUrl).orElse("");
    }
    static String next(String query, String filter, Page page, boolean playlist) {
        if (!Page.isValid(page)) return "";
        String token = UUID.randomUUID().toString();
        synchronized (cursors) {
            if (cursors.size() >= 60) cursors.remove(cursors.keySet().iterator().next());
            cursors.put(token, new Cursor(query, filter, page, playlist, System.currentTimeMillis()));
        }
        return token;
    }
    static Cursor cursor(String token) throws IOException {
        Cursor cursor = cursors.get(token);
        if (cursor == null || System.currentTimeMillis() - cursor.at > 600_000) throw new IOException("These results expired. Search again.");
        return cursor;
    }
    static String validUrl(String value) throws IOException {
        try {
            URI uri = URI.create(value);
            if ("https".equals(uri.getScheme()) && Set.of("youtube.com", "www.youtube.com", "music.youtube.com", "m.youtube.com", "youtu.be").contains(uri.getHost())) return value;
        } catch (Exception ignored) {}
        throw new IOException("Use a YouTube Music song, artist or playlist link");
    }
    static String friendly(Exception error) {
        String text = error.getMessage() == null ? "" : error.getMessage();
        if (text.contains("429") || text.toLowerCase().contains("captcha")) return "The catalogue is limiting requests. Try again shortly.";
        if (error instanceof java.net.UnknownHostException || text.contains("connect")) return "You're offline. Downloaded and imported music is still available.";
        return "Couldn't load the catalogue. " + text.substring(0, Math.min(220, text.length()));
    }
    static class Transport extends Downloader {
        final HttpClient http = HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(12)).followRedirects(HttpClient.Redirect.NORMAL).build();
        @Override public Response execute(Request request) throws IOException {
            try {
                var builder = HttpRequest.newBuilder(URI.create(request.url())).timeout(java.time.Duration.ofSeconds(35)).header("User-Agent", AGENT);
                request.headers().forEach((key, values) -> { if (!Set.of("host", "connection", "content-length", "upgrade").contains(key.toLowerCase())) for (String value : values) builder.header(key, value); });
                builder.method(request.httpMethod(), request.dataToSend() == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofByteArray(request.dataToSend()));
                var response = http.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                return new Response(response.statusCode(), "", response.headers().map(), response.body(), response.uri().toString());
            } catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw new IOException("Request interrupted", interrupted); }
        }
    }
}
