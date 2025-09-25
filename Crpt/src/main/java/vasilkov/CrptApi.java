package vasilkov;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * Thread-safe клиент для работы с API Честного Знака.
 * Поддерживает ограничение количества запросов в указанный интервал времени.
 */
public class CrptApi {

    private static final String API_URL_TEMPLATE = "https://ismp.crpt.ru/api/v3/lk/documents/create?pg=%s";

    // Значения по умолчанию
    private static final int DEFAULT_REQUEST_TIMEOUT_SECONDS = 30;
    private static final int DEFAULT_SHUTDOWN_TIMEOUT_SECONDS = 5;
    private static final int SCHEDULER_REFRESH_PERIOD_SECONDS = 1;

    // Константы для заголовков
    private static final String HEADER_CONTENT_TYPE = "Content-Type";
    private static final String HEADER_AUTHORIZATION = "Authorization";
    private static final String CONTENT_TYPE_JSON = "application/json";
    private static final String BEARER_PREFIX = "Bearer ";

    // Константы для тела запроса
    private static final String DOCUMENT_FORMAT_MANUAL = "MANUAL";
    private static final String DOCUMENT_TYPE_INTRODUCE_GOODS = "LP_INTRODUCE_GOODS";

    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final Semaphore semaphore;
    private final ScheduledExecutorService scheduler;
    private final String authToken;

    /**
     * Конструктор API клиента с ограничением количества запросов.
     *
     * @param timeUnit     интервал времени (секунда, минута и пр.)
     * @param requestLimit максимальное количество запросов за указанный интервал
     * @param authToken    Bearer-токен для авторизации
     */
    public CrptApi(TimeUnit timeUnit, int requestLimit, String authToken) {
        this(timeUnit, requestLimit, authToken, HttpClient.newHttpClient(), new ObjectMapper());
    }

    /**
     * Расширенный конструктор для внедрения зависимостей.
     *
     * @param timeUnit     интервал времени (секунда, минута и пр.)
     * @param requestLimit максимальное количество запросов за указанный интервал
     * @param authToken    Bearer-токен для авторизации
     * @param httpClient   HTTP клиент
     * @param objectMapper JSON сериализатор
     */
    public CrptApi(
            TimeUnit timeUnit,
            int requestLimit,
            String authToken,
            HttpClient httpClient,
            ObjectMapper objectMapper
    ) {
        if (requestLimit <= 0) {
            throw new IllegalArgumentException("requestLimit must be > 0");
        }

        this.httpClient = httpClient;
        this.objectMapper = objectMapper;
        this.authToken = authToken;
        this.semaphore = new Semaphore(requestLimit, true);

        long periodMillis = timeUnit.toMillis(SCHEDULER_REFRESH_PERIOD_SECONDS);
        this.scheduler = Executors.newSingleThreadScheduledExecutor();
        scheduler.scheduleAtFixedRate(
                () -> semaphore.release(requestLimit - semaphore.availablePermits()),
                periodMillis,
                periodMillis,
                TimeUnit.MILLISECONDS
        );
    }

    /**
     * Корректное завершение работы API клиента (освобождение ресурсов).
     */
    public void shutdown() {
        scheduler.shutdown();
        try {
            if (!scheduler.awaitTermination(DEFAULT_SHUTDOWN_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                scheduler.shutdownNow();
            }
        } catch (InterruptedException e) {
            scheduler.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Создание документа для ввода в оборот товара, произведенного в РФ.
     * Метод блокируется при превышении лимита запросов и продолжает выполнение,
     * когда ограничение снова доступно.
     *
     * @param document     объект документа для сериализации в JSON
     * @param signature    подпись в виде строки
     * @param productGroup группа товара (pg)
     * @return тело ответа от API
     * @throws IOException          при ошибке отправки/получения ответа
     * @throws InterruptedException при прерывании потока ожидания
     */
    public String createDocument(
            Object document,
            String signature,
            String productGroup
    ) throws IOException, InterruptedException {

        semaphore.acquire();
        try {
            String jsonDoc = objectMapper.writeValueAsString(document);
            String base64Doc = Base64.getEncoder().encodeToString(jsonDoc.getBytes(StandardCharsets.UTF_8));

            RequestBody body = new RequestBody(
                    DOCUMENT_FORMAT_MANUAL,
                    base64Doc,
                    signature,
                    DOCUMENT_TYPE_INTRODUCE_GOODS
            );
            String requestJson = objectMapper.writeValueAsString(body);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(String.format(API_URL_TEMPLATE, productGroup)))
                    .header(HEADER_CONTENT_TYPE, CONTENT_TYPE_JSON)
                    .header(HEADER_AUTHORIZATION, BEARER_PREFIX + authToken)
                    .POST(HttpRequest.BodyPublishers.ofString(requestJson))
                    .timeout(Duration.ofSeconds(DEFAULT_REQUEST_TIMEOUT_SECONDS))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() >= 400) {
                throw new IOException(
                        "API request failed with status: " + response.statusCode() + ", body: " + response.body()
                );
            }

            return response.body();
        } catch (Exception e) {
            semaphore.release();
            throw e;
        }
    }

    /**
     * Тело запроса к API.
     */
    private static class RequestBody {
        public String document_format;
        public String product_document;
        public String signature;
        public String type;

        public RequestBody(String document_format, String product_document, String signature, String type) {
            this.document_format = document_format;
            this.product_document = product_document;
            this.signature = signature;
            this.type = type;
        }
    }
}
