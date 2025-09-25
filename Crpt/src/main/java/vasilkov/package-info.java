/**
 * Пакет содержит клиент для работы с API Честного Знака.
 * <p>
 * Основной класс:
 * {@link vasilkov.CrptApi} — потокобезопасный HTTP-клиент с поддержкой ограничения количества запросов
 * в заданный интервал времени. Предназначен для создания документов ввода товаров,
 * произведённых в РФ, в систему Честного Знака.
 * </p>
 *
 * <h2>Пример использования</h2>
 * <pre>{@code
 * CrptApi api = new CrptApi(TimeUnit.SECONDS, 10, "authToken");
 *
 * MyDocument document = new MyDocument(...);
 * String signature = "...";
 *
 * try {
 *     String response = api.createDocument(document, signature, productGroup);
 *     System.out.println("Response: " + response);
 * } finally {
 *     api.shutdown();
 * }
 * }</pre>
 *
 * В примере показано:
 * <ul>
 *   <li>Создание клиента с лимитом в 10 запросов в секунду</li>
 *   <li>Отправка документа с подписью</li>
 *   <li>Корректное завершение работы через {@link vasilkov.CrptApi#shutdown()}</li>
 * </ul>
 */
package vasilkov;
