import java.awt.Desktop;
import java.io.*;
import java.net.URI;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

public class ShortUrlApp {
    // Паттерн для проверки UUID
    private static final Pattern UUID_PATTERN = Pattern.compile(
            "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$"
    );
    private static final String CONFIG_FILE = "config.properties"; // файл с настройками

    // ============================================
    // Класс для хранения информации о короткой ссылке
    // ============================================
    static class ShortLink {
        final String originalUrl;       // Оригинальная длинная ссылка
        final String shortCode;         // Короткий код
        final String ownerUuid;         // UUID владельца ссылки
        final Instant createdAt;        // Когда создали ссылку
        final long ttlSeconds;          // Сколько живет ссылка (в секундах)
        int maxClicks;                  // Максимальное количество кликов
        int usedClicks;                 // Кол-во использованных кликов

        // Конструктор для новой ссылки
        ShortLink(String originalUrl, String shortCode, String ownerUuid,
                  long ttlSeconds, int maxClicks) {
            this.originalUrl = originalUrl;
            this.shortCode = shortCode;
            this.ownerUuid = ownerUuid;
            this.ttlSeconds = ttlSeconds;
            this.maxClicks = maxClicks;
            this.usedClicks = 0;  // Начинаем с нуля кликов
            this.createdAt = Instant.now(); // Запоминаем время создания
        }

        // Еще один конструктор для загрузки из файла
        ShortLink(String originalUrl, String shortCode, String ownerUuid,
                  long ttlSeconds, int maxClicks, int usedClicks, Instant createdAt) {
            this.originalUrl = originalUrl;
            this.shortCode = shortCode;
            this.ownerUuid = ownerUuid;
            this.ttlSeconds = ttlSeconds;
            this.maxClicks = maxClicks;
            this.usedClicks = usedClicks;
            this.createdAt = createdAt;
        }

        // Проверяем, не просрочилась ли ссылка
        // Сравниваем текущее время с временем создания + TTL
        boolean isExpired() {
            Instant now = Instant.now();
            long age = now.getEpochSecond() - createdAt.getEpochSecond();
            return age > ttlSeconds; // Если возраст больше TTL - значит просрочена
        }

        // Проверяем, не превысили ли лимит кликов
        boolean isLimitReached() {
            return usedClicks >= maxClicks; // Использовали все доступные клики
        }

        // Увеличиваем счетчик использований
        // Вызывается каждый раз, когда кто-то открывает ссылку
        void incrementUsage() {
            usedClicks++; // Увеличиваем на 1
        }

        // Обновляем максимальное количество кликов
        // Пользователь может изменить лимит через команду update
        void updateMaxClicks(int newMaxClicks) {
            this.maxClicks = newMaxClicks;
        }
    }

    // ============================================
    // Класс для работы с конфигурацией
    // Читает настройки из файла config.properties
    // ============================================
    static class AppConfig {
        private long linkTTL;       // Время жизни ссылки по умолчанию
        private int defaultLimit;   // Лимит кликов по умолчанию
        private String dataFile;    // Файл для хранения данных

        AppConfig() {
            loadProperties(); // Загружаем настройки при создании
        }

        // Загружаем настройки из файла
        // Если файла нет - используем значения по умолчанию
        private void loadProperties() {
            // Сначала ставим значения по умолчанию
            // 86400 секунд = 24 часа
            linkTTL = 86400;
            defaultLimit = 5; // 5 кликов по умолчанию
            dataFile = "shorturl_data.properties"; // Файл для данных

            File configFile = new File(CONFIG_FILE);
            if (!configFile.exists()) {
                System.out.println("[INFO] Конфигурационный файл не найден. Использую значения по умолчанию.");
                return; // Файла нет - выходим
            }

            // Пытаемся прочитать файл с настройками
            try (InputStream is = new FileInputStream(CONFIG_FILE)) {
                Properties props = new Properties();
                props.load(is); // Загружаем свойства

                // Читаем настройки из файла
                String ttlStr = props.getProperty("link.ttl");
                String limitStr = props.getProperty("link.defaultLimit");
                String dataFileStr = props.getProperty("data.file");

                // Парсим TTL, проверяем на ошибки
                if (ttlStr != null) {
                    try {
                        linkTTL = Long.parseLong(ttlStr);
                    } catch (NumberFormatException e) {
                        System.out.println("[WARN] Некорректное значение link.ttl: " + ttlStr + ". Использую значение по умолчанию: " + linkTTL);
                    }
                }

                // Парсим лимит кликов
                if (limitStr != null) {
                    try {
                        defaultLimit = Integer.parseInt(limitStr);
                    } catch (NumberFormatException e) {
                        System.out.println("[WARN] Некорректное значение link.defaultLimit: " + limitStr + ". Использую значение по умолчанию: " + defaultLimit);
                    }
                }

                // Читаем имя файла данных
                if (dataFileStr != null) {
                    dataFile = dataFileStr;
                }

                System.out.println("[INFO] Конфигурация загружена: TTL=" + linkTTL + ", defaultLimit=" + defaultLimit + ", dataFile=" + dataFile);

            } catch (IOException e) {
                System.out.println("Ошибка при загрузке конфигурации: " + e.getMessage());
                System.out.println("Использую значения по умолчанию: TTL=" + linkTTL + ", defaultLimit=" + defaultLimit + ", dataFile=" + dataFile);
            }
        }

        // Геттеры
        public long getLinkTTL() {
            return linkTTL;
        }

        public int getDefaultLimit() {
            return defaultLimit;
        }

        public String getDataFile() {
            return dataFile;
        }
    }

    // ============================================
    // Класс для хранения данных и работы с файлами
    // ============================================
    static class PersistentStorage {
        private final Map<String, ShortLink> links = new ConcurrentHashMap<>(); // Все ссылки по коду
        private final Map<String, Set<String>> userLinks = new ConcurrentHashMap<>(); // Ссылки по пользователям
        private final AppConfig config; // Конфигурация

        PersistentStorage(AppConfig config) {
            this.config = config;
            loadFromFile(); // Загружаем данные при старте
        }

        // Создаем новую короткую ссылку
        public ShortLink createLink(String uuid, String originalUrl, long ttlSeconds, int limit) {
            String shortCode = generateShortCode(); // Генерируем короткий код
            ShortLink link = new ShortLink(originalUrl, shortCode, uuid, ttlSeconds, limit);
            links.put(shortCode, link); // Сохраняем в мап
            // Добавляем в список ссылок пользователя
            userLinks.computeIfAbsent(uuid, k -> new HashSet<>()).add(shortCode);
            saveToFile(); // Сразу сохраняем в файл
            return link;
        }

        // Получаем ссылку по короткому коду
        public ShortLink getLink(String shortCode) {
            return links.get(shortCode); // Берем из мапы
        }

        // Удаляем ссылку
        public boolean removeLink(String shortCode, String requestingUserUuid) {
            ShortLink link = links.get(shortCode);
            if (link == null) return false; // Ссылка не найдена

            // Проверяем, что удаляет владелец
            if (!link.ownerUuid.equals(requestingUserUuid)) {
                return false; // Не владелец - нельзя удалять
            }

            // Удаляем из обеих мап
            links.remove(shortCode);
            Set<String> codes = userLinks.get(link.ownerUuid);
            if (codes != null) {
                codes.remove(shortCode);
            }
            saveToFile(); // Сохраняем изменения
            return true;
        }

        // Обновляем лимит кликов для ссылки
        public boolean updateLinkLimit(String shortCode, String requestingUserUuid, int newLimit) {
            ShortLink link = links.get(shortCode);
            if (link == null) return false;

            // Проверяем права доступа
            if (!link.ownerUuid.equals(requestingUserUuid)) {
                return false;
            }

            link.updateMaxClicks(newLimit); // Обновляем лимит
            saveToFile(); // Сохраняем
            return true;
        }

        // Увеличиваем счетчик использований и сохраняем
        // Важно сохранять сразу, чтобы не потерять данные
        public boolean incrementUsageAndSave(String shortCode) {
            ShortLink link = links.get(shortCode);
            if (link == null) return false;

            link.incrementUsage(); // +1 к использованию
            saveToFile(); // Сразу сохраняем в файл
            return true;
        }

        // Очистка просроченных ссылок и ссылок с исчерпанным лимитом
        public void cleanup() {
            boolean changed = false; // Флаг - были ли изменения
            List<String> expiredLinks = new ArrayList<>();     // Просроченные по времени
            List<String> limitReachedLinks = new ArrayList<>(); // Исчерпавшие лимит

            // Собираем ссылки для удаления
            // Сначала собираем в списки, потом удаляем, чтобы избежать ConcurrentModificationException
            for (String code : new HashSet<>(links.keySet())) {
                ShortLink link = links.get(code);
                if (link != null) {
                    if (link.isExpired()) {
                        expiredLinks.add(code);
                    } else if (link.isLimitReached()) {
                        limitReachedLinks.add(code);
                    }
                }
            }

            // Удаляем просроченные ссылки
            for (String code : expiredLinks) {
                ShortLink link = links.get(code);
                if (link != null) {
                    removeLink(code, link.ownerUuid);
                    System.out.println("[INFO] Ссылка " + code + " удалена (просрочена по времени)");
                    changed = true;
                }
            }

            // Удаляем ссылки с исчерпанным лимитом
            for (String code : limitReachedLinks) {
                ShortLink link = links.get(code);
                if (link != null) {
                    removeLink(code, link.ownerUuid);
                    System.out.println("[INFO] Ссылка " + code + " удалена (исчерпан лимит переходов: " +
                            link.usedClicks + "/" + link.maxClicks + ")");
                    changed = true;
                }
            }

            if (changed) {
                saveToFile(); // Сохраняем если были изменения
                System.out.println("[INFO] Очистка завершена. Удалено " +
                        (expiredLinks.size() + limitReachedLinks.size()) + " ссылок");
            } else {
                System.out.println("[INFO] Нет ссылок для очистки");
            }
        }

        // Получаем все ссылки пользователя
        public List<ShortLink> getLinksByUser(String userUuid) {
            List<ShortLink> list = new ArrayList<>();
            Set<String> codes = userLinks.get(userUuid);
            if (codes != null) {
                for (String code : codes) {
                    ShortLink link = links.get(code);
                    if (link != null) {
                        list.add(link); // Добавляем в список
                    }
                }
            }
            return list;
        }

        // Проверяем существование пользователя
        public boolean userExists(String userUuid) {
            return userLinks.containsKey(userUuid);
        }

        // Регистрируем нового пользователя
        public String registerUser() {
            String userUuid = UUID.randomUUID().toString(); // генерируем UUID
            userLinks.putIfAbsent(userUuid, new HashSet<>()); // создаем пустой список ссылок
            saveToFile(); // сохраняем
            return userUuid;
        }

        // Генерируем короткий код из UUID
        // Берем первые 8 символов
        private String generateShortCode() {
            return UUID.randomUUID().toString().substring(0, 8);
        }

        // Сохраняем все данные в файл
        private void saveToFile() {
            Properties props = new Properties();

            // Сохраняем информацию о ссылках
            for (ShortLink link : links.values()) {
                String prefix = "link." + link.shortCode + ".";
                props.setProperty(prefix + "originalUrl", link.originalUrl);
                props.setProperty(prefix + "ownerUuid", link.ownerUuid);
                props.setProperty(prefix + "createdAt", String.valueOf(link.createdAt.getEpochSecond()));
                props.setProperty(prefix + "ttlSeconds", String.valueOf(link.ttlSeconds));
                props.setProperty(prefix + "maxClicks", String.valueOf(link.maxClicks));
                props.setProperty(prefix + "usedClicks", String.valueOf(link.usedClicks));
            }

            // Сохраняем информацию о пользователях и их ссылках
            for (Map.Entry<String, Set<String>> entry : userLinks.entrySet()) {
                String userKey = "user." + entry.getKey() + ".links";
                String linksStr = String.join(",", entry.getValue()); // объединяем коды через запятую
                props.setProperty(userKey, linksStr);
            }

            // Записываем в файл
            try (OutputStream os = new FileOutputStream(config.getDataFile())) {
                props.store(os, "ShortURL Application Data");
                System.out.println("[DEBUG] Данные сохранены в файл: " + config.getDataFile());
            } catch (IOException e) {
                System.out.println("Ошибка при сохранении данных: " + e.getMessage());
            }
        }

        // Загружаем данные из файла
        // Сначала пользователей, потом ссылки - важно для корректного восстановления
        private void loadFromFile() {
            File file = new File(config.getDataFile());
            if (!file.exists()) {
                System.out.println("[INFO] Файл данных не найден: " + config.getDataFile() + ". Будет создан новый.");
                return; // файла нет - выходим
            }

            Properties props = new Properties();
            try (InputStream is = new FileInputStream(config.getDataFile())) {
                props.load(is); // загружаем свойства

                // Сначала загружаем пользователей и их ссылки
                for (String key : props.stringPropertyNames()) {
                    if (key.startsWith("user.") && key.endsWith(".links")) {
                        // Извлекаем UUID пользователя из ключа
                        String userUuid = key.substring(5, key.length() - 6);
                        String linksStr = props.getProperty(key);
                        Set<String> userLinkCodes = new HashSet<>();
                        if (linksStr != null && !linksStr.isEmpty()) {
                            String[] codes = linksStr.split(",");
                            for (String code : codes) {
                                if (!code.trim().isEmpty()) {
                                    userLinkCodes.add(code.trim()); // добавляем код ссылки
                                }
                            }
                        }
                        userLinks.put(userUuid, userLinkCodes);
                    }
                }

                // Затем загружаем информацию о ссылках
                for (String key : props.stringPropertyNames()) {
                    if (key.startsWith("link.") && key.endsWith(".originalUrl")) {
                        // Извлекаем shortCode из ключа
                        // ".originalUrl" = 12 символов, поэтому отнимаем 12
                        String shortCode = key.substring(5, key.length() - 12);

                        // Читаем все свойства ссылки
                        String originalUrl = props.getProperty("link." + shortCode + ".originalUrl");
                        String ownerUuid = props.getProperty("link." + shortCode + ".ownerUuid");
                        String createdAtStr = props.getProperty("link." + shortCode + ".createdAt");
                        String ttlSecondsStr = props.getProperty("link." + shortCode + ".ttlSeconds");
                        String maxClicksStr = props.getProperty("link." + shortCode + ".maxClicks");
                        String usedClicksStr = props.getProperty("link." + shortCode + ".usedClicks");

                        // Проверяем, что все свойства есть
                        if (originalUrl == null || ownerUuid == null || createdAtStr == null ||
                                ttlSecondsStr == null || maxClicksStr == null || usedClicksStr == null) {
                            System.out.println("[WARN] Пропущена неполная запись ссылки: " + shortCode);
                            continue; // пропускаем неполные записи
                        }

                        try {
                            // Парсим числовые значения
                            long createdAt = Long.parseLong(createdAtStr);
                            long ttlSeconds = Long.parseLong(ttlSecondsStr);
                            int maxClicks = Integer.parseInt(maxClicksStr);
                            int usedClicks = Integer.parseInt(usedClicksStr);

                            // Создаем объект ссылки
                            ShortLink link = new ShortLink(originalUrl, shortCode, ownerUuid,
                                    ttlSeconds, maxClicks, usedClicks,
                                    Instant.ofEpochSecond(createdAt));
                            links.put(shortCode, link);

                        } catch (NumberFormatException e) {
                            System.out.println("[WARN] Ошибка парсинга данных для ссылки " + shortCode + ": " + e.getMessage());
                        }
                    }
                }

                System.out.println("[INFO] Загружено " + links.size() + " ссылок и " + userLinks.size() + " пользователей из файла: " + config.getDataFile());

            } catch (IOException e) {
                System.out.println("Ошибка при загрузке данных: " + e.getMessage());
            }
        }
    }

    // ============================================
    // Главный класс приложения
    // Здесь обрабатываются команды пользователя
    // ============================================
    private final PersistentStorage storage; // Хранилище данных
    private final AppConfig config;          // Конфигурация
    private final Scanner scanner = new Scanner(System.in); // Для чтения ввода
    private String currentUserUuid = null;   // Текущий пользователь

    public ShortUrlApp() {
        this.config = new AppConfig();
        this.storage = new PersistentStorage(config);
    }

    // Точка входа в программу
    public static void main(String[] args) {
        ShortUrlApp app = new ShortUrlApp();
        app.run(); // Запускаем приложение
    }

    // Главный цикл приложения
    // Читаем команды и выполняет их
    private void run() {
        System.out.println("Добро пожаловать в сервис сокращения ссылок!");
        System.out.println("Введите 'help' для справки по доступным командам.");
        showCurrentUser(); // Показываем текущего пользователя

        // Бесконечный цикл обработки команд
        while (true) {
            System.out.print("\n> "); // Приглашение для ввода
            String line = scanner.nextLine().trim();
            if (line.isEmpty()) {
                continue; // Пустая строка - пропускаем
            }
            String[] parts = line.split("\\s+"); // Разбиваем на слова
            String command = parts[0].toLowerCase(); // Команда в нижнем регистре

            // Обрабатываем команды через switch
            switch (command) {
                case "help":
                    printHelp();
                    break;
                case "exit":
                    System.out.println("Выход из приложения...");
                    return; // Выходим из цикла и программы
                case "register":
                    doRegister();
                    break;
                case "login":
                    doLogin(parts);
                    break;
                case "logout":
                    doLogout();
                    break;
                case "create":
                    doCreate(parts);
                    break;
                case "open":
                    doOpen(parts);
                    break;
                case "list":
                    doList(parts);
                    break;
                case "delete":
                    doDelete(parts);
                    break;
                case "update":
                    doUpdate(parts);
                    break;
                case "cleanup":
                    doCleanup();
                    break;
                case "whoami":
                    showCurrentUser();
                    break;
                default:
                    System.out.println("Неизвестная команда. Введите 'help' для подсказки.");
                    break;
            }
        }
    }

    // Регистрация нового пользователя
    private void doRegister() {
        String userUuid = storage.registerUser();
        currentUserUuid = userUuid;
        System.out.println("Зарегистрирован новый пользователь. UUID: " + userUuid);
        System.out.println("Теперь вы вошли как текущий пользователь.");
    }

    // Автоматическая регистрация при создании ссылки
    // Если пользователь не залогинен - регистрируем автоматически
    private void autoRegister() {
        if (currentUserUuid == null) {
            String userUuid = storage.registerUser();
            currentUserUuid = userUuid;
            System.out.println("Автоматически зарегистрирован новый пользователь. UUID: " + userUuid);
        }
    }

    // Вход под существующим пользователем
    private void doLogin(String[] parts) {
        if (parts.length < 2) {
            System.out.println("Формат: login <uuid>");
            return;
        }

        String userUuid = parts[1];
        if (!isValidUuid(userUuid)) {
            System.out.println("Некорректный формат UUID.");
            return;
        }

        if (!storage.userExists(userUuid)) {
            System.out.println("Пользователь с UUID " + userUuid + " не найден.");
            System.out.println("Используйте команду 'register' для создания нового пользователя.");
            return;
        }

        currentUserUuid = userUuid;
        System.out.println("Успешный вход. Текущий пользователь: " + userUuid);
    }

    // Выход из текущей сессии
    // Просто обнуляем currentUserUuid
    private void doLogout() {
        if (currentUserUuid == null) {
            System.out.println("Вы не вошли в систему.");
        } else {
            System.out.println("Выход из системы. Пользователь: " + currentUserUuid);
            currentUserUuid = null;
        }
    }

    // Создать короткую ссылку
    // Можно указать URL и опционально лимит кликов
    private void doCreate(String[] parts) {
        if (parts.length < 2) {
            System.out.println("Формат: create <url> [<limit>]");
            return;
        }

        // Если пользователь не залогинен - регистрируем автоматически
        if (currentUserUuid == null) {
            autoRegister();
        }

        String originalUrl = parts[1];

        // Проверяем, что URL корректный
        // Должен начинаться с http:// или https://
        if (!isValidUrl(originalUrl)) {
            System.out.println("Ошибка: некорректный URL. URL должен начинаться с http:// или https://");
            System.out.println("Пример корректного URL: https://example.com");
            return;
        }

        int limit = config.getDefaultLimit(); // Лимит по умолчанию

        // Если пользователь указал лимит - используем его
        if (parts.length >= 3) {
            try {
                limit = Integer.parseInt(parts[2]);
                if (limit <= 0) {
                    System.out.println("Лимит должен быть положительным числом. Использую defaultLimit=" + config.getDefaultLimit());
                    limit = config.getDefaultLimit();
                }
            } catch (NumberFormatException e) {
                System.out.println("Некорректное значение лимита, использую defaultLimit=" + config.getDefaultLimit());
            }
        }

        // Создаем ссылку
        ShortLink link = storage.createLink(currentUserUuid, originalUrl, config.getLinkTTL(), limit);
        String shortUrl = "http://clck.ru/" + link.shortCode; // формируем короткий URL

        System.out.println("Ссылка сокращена. Короткий адрес: " + shortUrl);
        System.out.println("Создана пользователем: " + currentUserUuid);
    }

    // Проверяем, что URL выглядит корректно
    // Не полная валидация
    private boolean isValidUrl(String url) {
        if (url == null || url.trim().isEmpty()) {
            return false; // Пустой URL - невалидный
        }

        // Должен начинаться с http:// или https://
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            return false;
        }

        // После схемы должен быть хотя бы один символ
        String withoutScheme = url.substring(url.indexOf("://") + 3);
        if (withoutScheme.isEmpty()) {
            return false;
        }

        // Предупреждаем если нет точки в домене
        if (!withoutScheme.contains(".")) {
            System.out.println("Предупреждение: URL не содержит точку в доменной части. Пример корректного URL: https://example.com");
            // Не блокируем, но предупреждаем
        }

        return true;
    }

    // Открыть короткую ссылку в браузере
    // Можно указать либо короткий код, либо полный короткий URL
    private void doOpen(String[] parts) {
        if (parts.length < 2) {
            System.out.println("Формат: open <shortCodeOrShortUrl>");
            return;
        }
        String input = parts[1].trim();

        String shortCode;
        // Если ввели полный URL - извлекаем код
        if (input.startsWith("http://clck.ru/") || input.startsWith("https://clck.ru/")) {
            shortCode = input.substring(input.lastIndexOf('/') + 1);
        } else {
            shortCode = input; // Иначе считаем что ввели код
        }

        // Ищем ссылку
        ShortLink link = storage.getLink(shortCode);
        if (link == null) {
            System.out.println("Ссылка не найдена.");
            return;
        }

        // Проверяем не просрочена ли
        if (link.isExpired()) {
            System.out.println("Ссылка недоступна: срок жизни истёк. Удаляем...");
            storage.removeLink(shortCode, link.ownerUuid);
            return;
        }

        // Проверяем не исчерпан ли лимит
        if (link.isLimitReached()) {
            System.out.println("Ссылка недоступна: исчерпан лимит переходов.");
            return;
        }

        // Увеличиваем счетчик использований и сохраняем
        storage.incrementUsageAndSave(shortCode);

        // Пытаемся открыть в браузере
        try {
            Desktop.getDesktop().browse(new URI(link.originalUrl));
            System.out.println("Открыта в браузере: " + link.originalUrl);
            System.out.println("Использовано переходов: " + link.usedClicks + "/" + link.maxClicks);
        } catch (Exception e) {
            System.out.println("Не удалось открыть ссылку в браузере: " + e.getMessage());
        }
    }

    // Показать список ссылок
    private void doList(String[] parts) {
        String targetUuid;

        if (parts.length >= 2) {
            // Показать ссылки указанного пользователя
            targetUuid = parts[1];
            if (!isValidUuid(targetUuid)) {
                System.out.println("Некорректный формат UUID.");
                return;
            }
        } else if (currentUserUuid != null) {
            // Показать ссылки текущего пользователя
            targetUuid = currentUserUuid;
        } else {
            System.out.println("Формат: list [<uuid>]");
            System.out.println("Или войдите в систему для просмотра своих ссылок.");
            return;
        }

        // Получаем ссылки пользователя
        List<ShortLink> links = storage.getLinksByUser(targetUuid);
        if (links.isEmpty()) {
            System.out.println("У пользователя " + targetUuid + " пока нет коротких ссылок.");
            return;
        }

        // Выводим список
        System.out.println("Ссылки пользователя " + targetUuid + ":");
        for (ShortLink link : links) {
            // Определяем статус ссылки
            String status = link.isExpired() ? " [ПРОСРОЧЕНА]" :
                    link.isLimitReached() ? " [ЛИМИТ ИСЧЕРПАН]" : " [АКТИВНА]";
            System.out.println(" - Код: " + link.shortCode
                    + ", URL=" + link.originalUrl
                    + ", used=" + link.usedClicks + "/" + link.maxClicks
                    + status);
        }
    }

    // Удалить ссылку
    private void doDelete(String[] parts) {
        if (currentUserUuid == null) {
            System.out.println("Ошибка: вы не вошли в систему.");
            return;
        }

        if (parts.length < 2) {
            System.out.println("Формат: delete <shortCode>");
            return;
        }

        String shortCode = parts[1];
        boolean success = storage.removeLink(shortCode, currentUserUuid);
        if (success) {
            System.out.println("Ссылка " + shortCode + " успешно удалена.");
        } else {
            System.out.println("Не удалось удалить ссылку. Проверьте код ссылки и права доступа.");
        }
    }

    // Обновить лимит переходов для ссылки
    // Новый лимит не может быть меньше уже использованных переходов
    private void doUpdate(String[] parts) {
        if (currentUserUuid == null) {
            System.out.println("Ошибка: вы не вошли в систему.");
            return;
        }

        if (parts.length < 3) {
            System.out.println("Формат: update <shortCode> <newLimit>");
            return;
        }

        String shortCode = parts[1];
        int newLimit;

        try {
            newLimit = Integer.parseInt(parts[2]);
            if (newLimit <= 0) {
                System.out.println("Лимит должен быть положительным числом.");
                return;
            }
        } catch (NumberFormatException e) {
            System.out.println("Некорректное значение лимита.");
            return;
        }

        // Получаем ссылку для проверки
        ShortLink link = storage.getLink(shortCode);
        if (link == null) {
            System.out.println("Ссылка не найдена.");
            return;
        }

        // Проверяем, что новый лимит не меньше использованных переходов
        if (newLimit < link.usedClicks) {
            System.out.println("Ошибка: нельзя установить лимит (" + newLimit + ") меньше уже использованных переходов (" + link.usedClicks + ").");
            System.out.println("Минимальный допустимый лимит: " + link.usedClicks);
            return;
        }

        // Обновляем лимит
        boolean success = storage.updateLinkLimit(shortCode, currentUserUuid, newLimit);
        if (success) {
            System.out.println("Лимит для ссылки " + shortCode + " обновлен: " + newLimit);
        } else {
            System.out.println("Не удалось обновить лимит. Проверьте код ссылки и права доступа.");
        }
    }

    // Ручная очистка просроченных ссылок
    private void doCleanup() {
        storage.cleanup();
    }

    // Показать текущего пользователя
    private void showCurrentUser() {
        if (currentUserUuid == null) {
            System.out.println("Текущий пользователь: не вошел в систему");
        } else {
            System.out.println("Текущий пользователь: " + currentUserUuid);
        }
    }

    // Валидация UUID с помощью регулярного выражения
    private boolean isValidUuid(String uuid) {
        return UUID_PATTERN.matcher(uuid).matches();
    }

    // Вывод справки по командам
    private void printHelp() {
        System.out.println("Доступные команды:");
        System.out.println(" register                    - зарегистрировать нового пользователя");
        System.out.println(" login <uuid>               - войти под существующим пользователем");
        System.out.println(" logout                     - выйти из текущей сессии");
        System.out.println(" whoami                     - показать текущего пользователя");
        System.out.println(" create <url> [limit]       - создать короткую ссылку (авторегистрация при необходимости)");
        System.out.println(" open <shortCodeOrUrl>      - открыть короткую ссылку в браузере");
        System.out.println(" list [uuid]                - показать ссылки (текущего или указанного пользователя)");
        System.out.println(" delete <shortCode>         - удалить ссылку (только владелец)");
        System.out.println(" update <shortCode> <limit> - изменить лимит переходов (только владелец)");
        System.out.println(" cleanup                    - удалить просроченные по времени и лимиту ссылки");
        System.out.println(" exit                       - выйти из программы");
        System.out.println("\nРабота с пользователями:");
        System.out.println(" - При создании ссылки автоматически регистрируется новый пользователь, если вы не вошли в систему");
        System.out.println(" - Один пользователь может создавать множество ссылок");
        System.out.println(" - Все данные сохраняются между запусками приложения");
        System.out.println("\nКонфигурация:");
        System.out.println(" - Создайте файл config.properties в текущей директории для настройки параметров");
        System.out.println(" - Доступные параметры: link.ttl, link.defaultLimit, data.file");
    }
}
