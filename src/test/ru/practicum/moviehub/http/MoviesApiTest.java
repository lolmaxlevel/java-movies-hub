package ru.practicum.moviehub.http;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import ru.practicum.moviehub.model.Movie;
import ru.practicum.moviehub.store.MoviesStore;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Year;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class MoviesApiTest {
    private static final String BASE = "http://localhost:8080";
    private static final String JSON = "application/json; charset=UTF-8";
    private static final Gson GSON = new Gson();
    private static MoviesStore store;
    private static MoviesServer server;
    private static HttpClient client;

    @BeforeAll
    static void beforeAll() {
        store = new MoviesStore();
        server = new MoviesServer(store, 8080);
        server.start();
        client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(2))
                .build();
    }

    @BeforeEach
    void beforeEach() {
        store.clear();
    }

    @AfterAll
    static void afterAll() {
        if (server != null) {
            server.stop();
        }
    }

    @Test
    void getMovies_whenEmpty_returnsEmptyArray() throws Exception {
        HttpResponse<String> resp = send("GET", "/movies");

        assertResponse(200, resp);
        assertEquals("[]", resp.body().trim(), "Ожидается пустой JSON-массив");
    }

    @Test
    void getMovies_returnsStoredMovies() throws Exception {
        Movie movie = store.add("Груз 200", 2007);
        HttpResponse<String> resp = send("GET", "/movies");

        assertResponse(200, resp);
        List<Movie> movies = GSON.fromJson(resp.body(), new ListOfMoviesTypeToken().getType());
        assertEquals(1, movies.size());
        assertMovie(movie.id(), "Груз 200", 2007, movies.getFirst());
    }

    @Test
    void postMovie_createsMovieWithId() throws Exception {
        HttpResponse<String> resp = post("{\"title\":\"Джентльмены\",\"year\":2019}", JSON);

        assertResponse(201, resp);
        Movie movie = GSON.fromJson(resp.body(), Movie.class);
        assertTrue(movie.id() > 0);
        assertMovie(movie.id(), "Джентльмены", 2019, movie);
        assertMovie(movie.id(), "Джентльмены", 2019, store.findById(movie.id()));
    }

    @Test
    void postMovie_rejectsBlankTitle() throws Exception {
        assertValidationError(post("{\"title\":\"  \",\"year\":2007}", JSON));
    }

    @Test
    void postMovie_rejectsTitleOver100Characters() throws Exception {
        assertValidationError(post("{\"title\":\"" + "а".repeat(101) + "\",\"year\":2007}", JSON));
    }

    @Test
    void postMovie_rejectsYearOutsideAllowedRange() throws Exception {
        assertValidationError(post("{\"title\":\"Форрест Гамп\",\"year\":1887}", JSON));
        int futureYear = Year.now().getValue() + 2;
        assertValidationError(post("{\"title\":\"Форрест Гамп\",\"year\":" + futureYear + "}", JSON));
    }

    @Test
    void postMovie_acceptsTitleAndYearAtAllowedLimits() throws Exception {
        String title = "а".repeat(100);
        assertResponse(201, post("{\"title\":\"" + title + "\",\"year\":1888}", JSON));
        int nextYear = Year.now().getValue() + 1;
        assertResponse(201, post("{\"title\":\"Форрест Гамп\",\"year\":" + nextYear + "}", JSON));
    }

    @Test
    void postMovie_reportsBothValidationErrors() throws Exception {
        HttpResponse<String> resp = post("{\"title\":123,\"year\":\"2007\"}", JSON);

        assertValidationError(resp);
        assertEquals(2, JsonParser.parseString(resp.body()).getAsJsonObject()
                .getAsJsonArray("details").size());
        assertTrue(store.findAll().isEmpty());
    }

    @Test
    void postMovie_rejectsUnsupportedContentType() throws Exception {
        assertError(415, post("{\"title\":\"Груз 200\",\"year\":2007}", "text/plain"));
    }

    @Test
    void postMovie_rejectsMalformedJson() throws Exception {
        assertError(400, post("{\"title\":", JSON));
        assertError(400, post("{title:\"Груз 200\",year:2007}", JSON));
    }

    @Test
    void getMovie_returnsMovieById() throws Exception {
        Movie movie = store.add("Форрест Гамп", 1994);
        HttpResponse<String> resp = send("GET", "/movies/" + movie.id());

        assertResponse(200, resp);
        assertMovie(movie.id(), "Форрест Гамп", 1994, GSON.fromJson(resp.body(), Movie.class));
    }

    @Test
    void getMovie_returns404ForMissingMovie() throws Exception {
        assertError(404, send("GET", "/movies/1"));
    }

    @Test
    void getMovie_returns400ForInvalidId() throws Exception {
        assertError(400, send("GET", "/movies/abc"));
    }

    @Test
    void deleteMovie_removesMovieAndReturnsEmptyBody() throws Exception {
        Movie movie = store.add("Джентльмены", 2019);
        String path = "/movies/" + movie.id();

        HttpResponse<String> resp = send("DELETE", path);

        assertResponse(204, resp);
        assertEquals("", resp.body());
        assertError(404, send("GET", path));
    }

    @Test
    void deleteMovie_returns404ForMissingMovie() throws Exception {
        assertError(404, send("DELETE", "/movies/1"));
    }

    @Test
    void deleteMovie_returns400ForInvalidId() throws Exception {
        assertError(400, send("DELETE", "/movies/abc"));
    }

    @Test
    void getMoviesByYear_returnsOnlyMatchingMovies() throws Exception {
        store.add("Джентльмены", 2019);
        Movie movie = store.add("Форрест Гамп", 1994);
        HttpResponse<String> resp = send("GET", "/movies?year=1994");

        assertResponse(200, resp);
        List<Movie> movies = GSON.fromJson(resp.body(), new ListOfMoviesTypeToken().getType());
        assertEquals(1, movies.size());
        assertMovie(movie.id(), "Форрест Гамп", 1994, movies.getFirst());
    }

    @Test
    void getMoviesByYear_returnsEmptyArrayWhenNoneMatch() throws Exception {
        store.add("Груз 200", 2007);
        HttpResponse<String> resp = send("GET", "/movies?year=1994");

        assertResponse(200, resp);
        assertEquals("[]", resp.body());
    }

    @Test
    void getMoviesByYear_rejectsInvalidQuery() throws Exception {
        assertError(400, send("GET", "/movies?year=abc"));
        assertError(400, send("GET", "/movies?year="));
        assertError(400, send("GET", "/movies?title=movie"));
    }

    @Test
    void unsupportedMethod_returns405() throws Exception {
        assertError(405, send("PUT", "/movies"));
        assertError(405, send("POST", "/movies/1"));
        HttpResponse<String> head = send("HEAD", "/movies");
        assertResponse(405, head);
        assertEquals("", head.body());
    }

    private static HttpResponse<String> send(String method, String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(BASE + path))
                .method(method, HttpRequest.BodyPublishers.noBody())
                .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static HttpResponse<String> post(String body, String contentType) throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(BASE + "/movies"))
                .header("Content-Type", contentType)
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static void assertResponse(int status, HttpResponse<String> response) {
        assertEquals(status, response.statusCode());
        assertEquals(JSON, response.headers().firstValue("Content-Type").orElse(""));
    }

    private static JsonObject assertError(int status, HttpResponse<String> response) {
        assertResponse(status, response);
        JsonObject error = JsonParser.parseString(response.body()).getAsJsonObject();
        assertTrue(error.get("error").isJsonPrimitive());
        assertTrue(error.get("error").getAsJsonPrimitive().isString());
        assertFalse(error.get("error").getAsString().isBlank());
        return error;
    }

    private static void assertValidationError(HttpResponse<String> response) {
        JsonObject error = assertError(422, response);
        assertFalse(error.getAsJsonArray("details").isEmpty());
        error.getAsJsonArray("details").forEach(detail ->
                assertTrue(detail.getAsJsonPrimitive().isString()));
    }

    private static void assertMovie(int id, String title, int year, Movie movie) {
        assertEquals(id, movie.id());
        assertEquals(title, movie.title());
        assertEquals(year, movie.year());
    }
}
