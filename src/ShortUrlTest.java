import org.junit.jupiter.api.*;
import java.io.*;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * ТЕСТЫ для сервиса сокращения ссылок
 * Unit-тесты: 11 тестов
 * Интеграционные тесты: 6 тестов
 * Всего: 17 тестов
 */
public class ShortUrlTest {

    private ShortUrlApp.PersistentStorage storage;
    private ShortUrlApp.AppConfig config;
    private File testDataFile;

    @BeforeEach
    void setUp() {
        // Создаем конфиг с тестовым файлом данных
        config = new ShortUrlApp.AppConfig() {
            @Override
            public String getDataFile() {
                return "test_data_final.properties"; // Уникальное имя для финальных тестов
            }
        };
        storage = new ShortUrlApp.PersistentStorage(config);
        testDataFile = new File("test_data_final.properties");
    }

    @AfterEach
    void tearDown() {
        // Очищаем тестовые файлы после каждого теста
        if (testDataFile.exists()) {
            testDataFile.delete();
        }
    }

    @Test
    @DisplayName("Unit: Создание ShortLink с корректными параметрами")
    void testShortLinkCreation() {
        System.out.println("🧪 Unit: Тестируем создание ShortLink...");

        String originalUrl = "https://example.com";
        String shortCode = "abc123";
        String ownerUuid = "test-uuid";
        long ttl = 3600;
        int maxClicks = 5;

        ShortUrlApp.ShortLink link = new ShortUrlApp.ShortLink(
                originalUrl, shortCode, ownerUuid, ttl, maxClicks
        );

        assertEquals(originalUrl, link.originalUrl);
        assertEquals(shortCode, link.shortCode);
        assertEquals(ownerUuid, link.ownerUuid);
        assertEquals(ttl, link.ttlSeconds);
        assertEquals(maxClicks, link.maxClicks);
        assertEquals(0, link.usedClicks);
        assertNotNull(link.createdAt);

        System.out.println("✅ ShortLink создается корректно");
    }

    @Test
    @DisplayName("Unit: Проверка истечения срока жизни ссылки")
    void testShortLinkExpiration() throws InterruptedException {
        System.out.println("🧪 Unit: Тестируем проверку TTL...");

        // Создаем ссылку с TTL = 1 секунда
        ShortUrlApp.ShortLink link = new ShortUrlApp.ShortLink(
                "https://example.com", "test123", "owner123", 1, 5
        );

        // Ссылка только что создана - не должна быть просрочена
        assertFalse(link.isExpired(), "Новая ссылка не должна быть просрочена");

        // Ждем 2 секунды
        Thread.sleep(2000);

        assertTrue(link.isExpired(), "Ссылка должна быть просрочена после TTL");
        System.out.println("✅ Проверка TTL работает корректно");
    }

    @Test
    @DisplayName("Unit: Проверка достижения лимита переходов")
    void testShortLinkLimitReached() {
        System.out.println("🧪 Unit: Тестируем проверку лимита переходов...");

        ShortUrlApp.ShortLink link = new ShortUrlApp.ShortLink(
                "https://example.com", "test123", "owner123", 3600, 3
        );

        // Изначально лимит не достигнут
        assertFalse(link.isLimitReached());

        // Симулируем 3 перехода
        link.incrementUsage(); // 1
        link.incrementUsage(); // 2
        link.incrementUsage(); // 3

        assertTrue(link.isLimitReached(), "Лимит должен быть достигнут после 3 переходов");
        assertEquals(3, link.usedClicks, "Счетчик должен быть равен 3");
        System.out.println("✅ Проверка лимита переходов работает корректно");
    }

    @Test
    @DisplayName("Unit: Обновление максимального количества кликов")
    void testShortLinkUpdateMaxClicks() {
        System.out.println("🧪 Unit: Тестируем обновление лимита...");

        ShortUrlApp.ShortLink link = new ShortUrlApp.ShortLink(
                "https://example.com", "test123", "owner123", 3600, 5
        );

        assertEquals(5, link.maxClicks);

        link.updateMaxClicks(10);
        assertEquals(10, link.maxClicks, "Лимит должен обновиться на 10");

        System.out.println("✅ Обновление лимита работает корректно");
    }

    @Test
    @DisplayName("Unit: Загрузка ShortLink из файла (все поля)")
    void testShortLinkLoadFromFile() {
        System.out.println("🧪 Unit: Тестируем загрузку ShortLink из файла...");

        Instant testTime = Instant.now().minusSeconds(1000);
        ShortUrlApp.ShortLink link = new ShortUrlApp.ShortLink(
                "https://loaded.com", "loaded123", "owner456",
                7200, 10, 3, testTime
        );

        assertEquals("https://loaded.com", link.originalUrl);
        assertEquals("loaded123", link.shortCode);
        assertEquals("owner456", link.ownerUuid);
        assertEquals(7200, link.ttlSeconds);
        assertEquals(10, link.maxClicks);
        assertEquals(3, link.usedClicks);
        assertEquals(testTime, link.createdAt);

        System.out.println("✅ Загрузка из файла работает корректно");
    }

    @Test
    @DisplayName("Unit: Конфигурация загружается корректно")
    void testAppConfigLoadsSuccessfully() {
        System.out.println("🧪 Unit: Тестируем загрузку конфигурации...");

        ShortUrlApp.AppConfig config = new ShortUrlApp.AppConfig();

        // Вместо проверки конкретных чисел, проверяем что значения разумные
        assertTrue(config.getLinkTTL() > 0, "TTL должен быть положительным");
        assertTrue(config.getDefaultLimit() > 0, "Лимит должен быть положительным");
        assertNotNull(config.getDataFile(), "Файл данных не должен быть null");

        System.out.println("✅ Конфигурация загружается корректно:");
        System.out.println("   TTL: " + config.getLinkTTL() + " секунд");
        System.out.println("   Default Limit: " + config.getDefaultLimit());
        System.out.println("   Data File: " + config.getDataFile());
    }

    @Test
    @DisplayName("Unit: Создание и получение ссылки в хранилище")
    void testPersistentStorageCreateAndGet() {
        System.out.println("🧪 Unit: Тестируем создание и получение ссылки...");

        String userUuid = storage.registerUser();
        ShortUrlApp.ShortLink createdLink = storage.createLink(
                userUuid, "https://google.com", 3600, 5
        );

        // Получаем ссылку обратно
        ShortUrlApp.ShortLink retrievedLink = storage.getLink(createdLink.shortCode);

        assertNotNull(retrievedLink);
        assertEquals(createdLink.originalUrl, retrievedLink.originalUrl);
        assertEquals(createdLink.shortCode, retrievedLink.shortCode);
        assertEquals(createdLink.ownerUuid, retrievedLink.ownerUuid);

        System.out.println("✅ Создание и получение ссылки работает");
    }

    @Test
    @DisplayName("Unit: Удаление ссылки владельцем")
    void testPersistentStorageRemoveByOwner() {
        System.out.println("🧪 Unit: Тестируем удаление ссылки владельцем...");

        String userUuid = storage.registerUser();
        ShortUrlApp.ShortLink link = storage.createLink(
                userUuid, "https://yandex.ru", 3600, 5
        );

        // Владелец может удалить свою ссылку
        boolean removed = storage.removeLink(link.shortCode, userUuid);
        assertTrue(removed, "Владелец должен удалить свою ссылку");

        // Ссылка должна исчезнуть
        assertNull(storage.getLink(link.shortCode));

        System.out.println("✅ Удаление владельцем работает");
    }

    @Test
    @DisplayName("Unit: Попытка удаления чужой ссылки")
    void testPersistentStorageRemoveByOtherUser() {
        System.out.println("🧪 Unit: Тестируем попытку удаления чужой ссылки...");

        String ownerUuid = storage.registerUser();
        String otherUserUuid = storage.registerUser();

        ShortUrlApp.ShortLink link = storage.createLink(
                ownerUuid, "https://example.com", 3600, 5
        );

        // Чужой пользователь не может удалить ссылку
        boolean removed = storage.removeLink(link.shortCode, otherUserUuid);
        assertFalse(removed, "Чужой пользователь не может удалить ссылку");

        // Ссылка должна остаться
        assertNotNull(storage.getLink(link.shortCode));

        System.out.println("✅ Защита от удаления чужой ссылки работает");
    }

    @Test
    @DisplayName("Unit: Обновление лимита переходов")
    void testPersistentStorageUpdateLimit() {
        System.out.println("🧪 Unit: Тестируем обновление лимита...");

        String userUuid = storage.registerUser();
        ShortUrlApp.ShortLink link = storage.createLink(
                userUuid, "https://example.com", 3600, 5
        );

        // Используем 2 перехода
        storage.incrementUsageAndSave(link.shortCode);
        storage.incrementUsageAndSave(link.shortCode);

        // Обновляем лимит (должен быть не меньше использованных переходов)
        boolean updated = storage.updateLinkLimit(link.shortCode, userUuid, 10);
        assertTrue(updated, "Лимит должен обновиться");

        ShortUrlApp.ShortLink updatedLink = storage.getLink(link.shortCode);
        assertEquals(10, updatedLink.maxClicks);
        assertEquals(2, updatedLink.usedClicks);

        System.out.println("✅ Обновление лимита работает");
    }

    @Test
    @DisplayName("Unit: Очистка просроченных ссылок")
    void testPersistentStorageCleanup() throws InterruptedException {
        System.out.println("🧪 Unit: Тестируем очистку просроченных ссылок...");

        String userUuid = storage.registerUser();

        // Создаем ссылку с очень коротким TTL
        ShortUrlApp.ShortLink expiredLink = storage.createLink(
                userUuid, "https://expired.com", 1, 5  // TTL = 1 секунда
        );

        // Создаем нормальную ссылку
        ShortUrlApp.ShortLink normalLink = storage.createLink(
                userUuid, "https://normal.com", 3600, 5
        );

        // Ждем, чтобы первая ссылка просрочилась
        Thread.sleep(2000);

        // Запускаем очистку
        storage.cleanup();

        // Проверяем результаты
        assertNull(storage.getLink(expiredLink.shortCode), "Просроченная ссылка должна быть удалена");
        assertNotNull(storage.getLink(normalLink.shortCode), "Нормальная ссылка должна остаться");

        System.out.println("✅ Очистка просроченных ссылок работает");
    }

    @Test
    @DisplayName("Integration: Полный цикл - создание и открытие ссылки")
    void testIntegrationCreateAndOpen() {
        System.out.println("🧪 Integration: Тестируем полный цикл создания и открытия...");

        String userUuid = storage.registerUser();
        ShortUrlApp.ShortLink link = storage.createLink(
                userUuid, "https://github.com", 3600, 3
        );

        // Проверяем, что ссылка создалась корректно
        assertNotNull(link);
        assertEquals("https://github.com", link.originalUrl);
        assertEquals(0, link.usedClicks);

        // Симулируем открытие ссылки
        boolean incremented = storage.incrementUsageAndSave(link.shortCode);
        assertTrue(incremented);

        ShortUrlApp.ShortLink afterClick = storage.getLink(link.shortCode);
        assertEquals(1, afterClick.usedClicks);

        System.out.println("✅ Полный цикл создания и открытия работает");
    }

    @Test
    @DisplayName("Integration: Мультипользовательский режим")
    void testIntegrationMultipleUsers() {
        System.out.println("🧪 Integration: Тестируем мультипользовательский режим...");

        // Создаем двух пользователей
        String user1 = storage.registerUser();
        String user2 = storage.registerUser();

        // Оба создают ссылки на один URL
        ShortUrlApp.ShortLink link1 = storage.createLink(
                user1, "https://same-url.com", 3600, 5
        );
        ShortUrlApp.ShortLink link2 = storage.createLink(
                user2, "https://same-url.com", 3600, 5
        );

        // У них должны быть РАЗНЫЕ короткие коды
        assertNotEquals(link1.shortCode, link2.shortCode,
                "Разные пользователи должны получать разные коды для одного URL");

        // Каждый видит только свои ссылки
        List<ShortUrlApp.ShortLink> user1Links = storage.getLinksByUser(user1);
        List<ShortUrlApp.ShortLink> user2Links = storage.getLinksByUser(user2);

        assertEquals(1, user1Links.size());
        assertEquals(1, user2Links.size());
        assertEquals(link1.shortCode, user1Links.get(0).shortCode);
        assertEquals(link2.shortCode, user2Links.get(0).shortCode);

        System.out.println("✅ Мультипользовательский режим работает");
    }

    @Test
    @DisplayName("Integration: Ограничение переходов по лимиту")
    void testIntegrationClickLimit() {
        System.out.println("🧪 Integration: Тестируем ограничение переходов...");

        String userUuid = storage.registerUser();
        ShortUrlApp.ShortLink link = storage.createLink(
                userUuid, "https://limited.com", 3600, 2  // Лимит = 2 перехода
        );

        // Первый переход - OK
        storage.incrementUsageAndSave(link.shortCode);

        // Второй переход - OK
        storage.incrementUsageAndSave(link.shortCode);

        // После второго перехода лимит достигнут
        ShortUrlApp.ShortLink afterTwoClicks = storage.getLink(link.shortCode);
        assertTrue(afterTwoClicks.isLimitReached());
        assertEquals(2, afterTwoClicks.usedClicks);

        System.out.println("✅ Ограничение переходов работает");
    }

    @Test
    @DisplayName("Integration: Автоматическая регистрация пользователей")
    void testIntegrationAutoRegistration() {
        System.out.println("🧪 Integration: Тестируем автоматическую регистрацию...");

        // Регистрируем нового пользователя
        String newUserUuid = storage.registerUser();
        assertNotNull(newUserUuid, "Должен создаться UUID пользователя");

        // Новый пользователь может создать ссылку
        ShortUrlApp.ShortLink link = storage.createLink(
                newUserUuid, "https://auto-reg.com", 3600, 5
        );
        assertNotNull(link, "Новый пользователь должен создавать ссылки");

        System.out.println("✅ Автоматическая регистрация работает");
    }

    @Test
    @DisplayName("Integration: Управление ссылками пользователем")
    void testIntegrationUserLinkManagement() {
        System.out.println("🧪 Integration: Тестируем управление ссылками...");

        String userUuid = storage.registerUser();

        // Создаем несколько ссылок
        ShortUrlApp.ShortLink link1 = storage.createLink(userUuid, "https://link1.com", 3600, 5);
        ShortUrlApp.ShortLink link2 = storage.createLink(userUuid, "https://link2.com", 3600, 5);

        // Получаем все ссылки пользователя
        List<ShortUrlApp.ShortLink> userLinks = storage.getLinksByUser(userUuid);

        assertEquals(2, userLinks.size(), "Пользователь должен видеть все свои ссылки");

        // Удаляем одну ссылку
        boolean removed = storage.removeLink(link1.shortCode, userUuid);
        assertTrue(removed, "Пользователь должен удалять свои ссылки");

        // Проверяем, что осталась только одна ссылка
        userLinks = storage.getLinksByUser(userUuid);
        assertEquals(1, userLinks.size(), "После удаления должна остаться 1 ссылка");
        assertEquals(link2.shortCode, userLinks.get(0).shortCode);

        System.out.println("✅ Управление ссылками работает");
    }

    @Test
    @DisplayName("Integration: Сохранение и восстановление данных")
    void testIntegrationPersistence() {
        System.out.println("🧪 Integration: Тестируем сохранение данных между запусками...");

        String userUuid = storage.registerUser();
        ShortUrlApp.ShortLink originalLink = storage.createLink(
                userUuid, "https://persistence-test.com", 3600, 5
        );

        // Симулируем несколько переходов
        storage.incrementUsageAndSave(originalLink.shortCode);
        storage.incrementUsageAndSave(originalLink.shortCode);

        // Создаем НОВОЕ хранилище - оно должно загрузить данные из файла
        ShortUrlApp.PersistentStorage newStorage = new ShortUrlApp.PersistentStorage(config);

        // Проверяем, что данные сохранились
        ShortUrlApp.ShortLink loadedLink = newStorage.getLink(originalLink.shortCode);
        assertNotNull(loadedLink, "Ссылка должна загрузиться из файла");
        assertEquals(originalLink.originalUrl, loadedLink.originalUrl);
        assertEquals(2, loadedLink.usedClicks, "Счетчик переходов должен сохраниться");

        System.out.println("✅ Сохранение данных между запусками работает");
    }
}
