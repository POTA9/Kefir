# Кефир — Приватный E2EE Мессенджер для Android

**Кефир** — это Android-приложение (клиент веб-мессенджера) со сквозным шифрованием (E2EE) на базе Firebase Realtime Database и фоновыми уведомлениями. Интерфейс работает внутри изолированного `WebView` по защищённому контексту `WebViewAssetLoader`, ключи шифрования остаются только на устройстве в `localStorage`, а нативный фоновый сервис отслеживает входящие сообщения даже при свёрнутом приложении или выключенном экране.

🔗 [Скачать Кефир](https://www.google.com/search?q=https%3A%2F%2Fgithub.com%2FPOTA9%2FKefir%2Freleases)

🔗 [Открыть Кефир (веб-версия)](https://www.google.com/search?q=https%3A%2F%2Fpota9.github.io%2F-%2F)

## ✨ Возможности

* **🔒 Сквозное шифрование (E2EE):** Сообщения и тексты цитат (`replyTo`) шифруются на стороне клиента с помощью Web Crypto API (`AES-GCM`, 256 бит) со случайным 12-байтным `iv`. Ключи комнат (`e2ee_rooms`) хранятся только локально внутри `WebView` и не передаются ни на сервер, ни в фоновый сервис.
* **🔔 Уведомления в фоне:** Нативный `KefirBackgroundService` (`ForegroundService`) поддерживает соединение с Firebase Realtime Database в фоне, присылает пуш-уведомления о новых сообщениях (без раскрытия их текста) и открывает нужный чат по нажатию.
* **🔄 Автозапуск после перезагрузки:** `BootReceiver` автоматически запускает фоновый сервис уведомлений после перезагрузки смартфона, если у вас есть сохранённые комнаты.
* **💬 Приватные комнаты:** Создание комнат с криптостойким 8-символьным кодом (`ROOM_ID`, генерируется через `crypto.getRandomValues`) и опциональным названием.
* **🔑 Подключение по ключу и QR-код:** Ключ передаётся в формате `ROOM_ID:KEY_BASE64`. В списке комнат есть быстрое копирование ключа в системный буфер обмена Android, а в шапке активного чата — кнопка **«QR ключа»** с генерацией QR-кода.
* **📱 Адаптивный интерфейс и свайпы:** Нативная обработка кнопки «Назад», клавиатуры (`adjustResize`), диалогов ввода названия комнаты, сортировки комнат перетаскиванием и свайпов влево/вправо для боковой панели.
* **🟢 Онлайн-статусы:** Отслеживание общего числа пользователей в сети и активности внутри конкретной комнаты (с индикаторами в списке комнат и в шапке чата).
* **✅ Статус доставки:** Отображение доставки сообщений и индикаторы непрочитанных в списке комнат.
* **🗑️ Управление сообщениями и ответы:**
  * Удаление своих сообщений для всех участников.
  * Ответы на сообщения (`replyTo`) с панелью цитирования над полем ввода и зашифрованной цитатой внутри сообщения (с обратной совместимостью для старых сообщений).
* **🧹 Автоматическая очистка по размеру:**
  * **По комнате (в приложении):** лимит **15 МБ** на комнату (`roomCleanupBySize` — проверка запускается раз в сутки только для сохранённых комнат пользователя и после каждого 10-го отправленного сообщения), без загрузки чужих комнат.
  * **Глобально по всей базе:** лимит **500 МБ** обслуживается на стороне сервера ботом в GitHub Actions веб-репозитория (запуск 1-го и 15-го числа каждого месяца), чтобы мобильные устройства не скачивали всю базу.
* **🎨 Цветовая идентификация:** Для сообщений собеседников генерируется цветной индикатор на основе `userId`.

## 🛠 Технологический стек

* **Android (Kotlin):** `minSdk 24` (Android 7.0+), `targetSdk 34` (Android 14), `AppCompat`, `WebViewAssetLoader` (`androidx.webkit`).
* **Фоновые уведомления:** `ForegroundService` (`dataSync`), `Firebase Realtime Database Android SDK` (`20.3.1`), `BootReceiver`.
* **Веб-слой (`assets/www/index.html`):** HTML5, CSS3, Vanilla JavaScript, Web Crypto API (`AES-GCM`, 256-bit), Firebase JS SDK v9.6.1, Font Awesome 6, `qrcode` v1.5.1.
* **Сборка APK:** Gradle 8.7, Android Gradle Plugin 8.5.2, GitHub Actions.

---

## 📲 Как собрать APK на GitHub и установить на телефон

1. Залейте все файлы проекта (обязательно включая скрытую папку `.github`) в репозиторий на GitHub:
   ```bash
   git init
   git add .
   git commit -m "Initial Kefir Android app"
   git branch -M main
   git remote add origin https://github.com/<ваш-логин>/<ваш-репозиторий>.git
   git push -u origin main
   ```
2. Откройте вкладку **Actions** в репозитории на GitHub и дождитесь завершения workflow **Build Android APK** (обычно 2–3 минуты).
3. Нажмите на завершённый запуск и скачайте артефакт **`kefir-messenger-apk`** — внутри архива будет готовый файл `app-debug.apk`.
4. Установите APK на телефон, разрешите отправку уведомлений при первом запуске.
5. **Для стабильных уведомлений в фоне** (особенно на Xiaomi MIUI/HyperOS, Samsung, Huawei): в настройках батареи выберите для «Кефир» режим **«Без ограничений»** и разрешите **Автозапуск**.

---

## 🚀 Как развернуть приложение на своей Firebase

Чтобы переключить Android-приложение на собственную базу данных Firebase:

### 1. Создайте проект Firebase

1. Перейдите в [Firebase Console](https://www.google.com/search?q=https%3A%2F%2Fconsole.firebase.google.com%2F).
2. Нажмите **«Создать проект»** и задайте имя (Google Analytics можно отключить).

### 2. Настройте Realtime Database

1. В боковом меню выберите **Realtime Database** → **«Создать базу данных»**.
2. Выберите ближайший регион сервера.
3. На этапе правил выберите запуск в тестовом режиме (после настройки замените правила на рекомендуемые ниже).

### 3. Получите конфигурацию Firebase

1. Откройте настройки проекта (**Project Overview** → шестерёнка → **«Общие»**).
2. В разделе **«Ваши приложения»** добавьте веб-приложение (`</>`) и скопируйте объект `firebaseConfig`:
   ```javascript
   const firebaseConfig = {
       apiKey: "AIzaSy...",
       authDomain: "your-project.firebaseapp.com",
       databaseURL: "https://your-project-default-rtdb.firebaseio.com",
       projectId: "your-project",
       storageBucket: "your-project.firebasestorage.app",
       messagingSenderId: "123456789",
       appId: "1:123456789:web:..."
   };
   ```

### 4. Обновите конфигурацию в проекте

Конфигурация задаётся в двух файлах (отдельно для интерфейса и для фонового сервиса уведомлений):

1. **Веб-интерфейс:** откройте `app/src/main/assets/www/index.html`, найдите объект `firebaseConfig` и подставьте свои значения.
2. **Фоновый сервис:** откройте `app/src/main/java/com/kefir/messenger/KefirBackgroundService.kt`, найдите метод `initFirebase()` и замените значения в `FirebaseOptions.Builder()`:
   ```kotlin
   val options = FirebaseOptions.Builder()
       .setApiKey("AIzaSy...")
       .setApplicationId("1:123456789:web:...")
       .setDatabaseUrl("https://your-project-default-rtdb.firebaseio.com")
       .setProjectId("your-project")
       .build()
   ```
3. Сохраните изменения и сделайте `git push` — GitHub Actions автоматически соберёт новый APK.

---

## 📜 Правила безопасности Firebase

В консоли Firebase перейдите в **Realtime Database** → вкладка **«Правила»** и опубликуйте:

```json
{
  "rules": {
    ".read": false,
    ".write": false,

    "presence": {
      ".read": true,
      "$uid": {
        ".write": true
      }
    },

    "rooms": {
      "$room_id": {
        ".read": true,
        ".write": true,

        "presence": {
          "$uid": {
            ".write": true
          }
        },

        "messages": {
          ".indexOn": ["ts"],
          "$message_id": {
            ".validate": "!newData.exists() || (newData.hasChildren(['data', 'from', 'ts']) && newData.child('data').isString() && newData.child('data').val().length <= 65536)"
          }
        }
      }
    }
  }
}
```

---

## 📁 Структура данных Firebase

```text
- presence (глобальный онлайн)
   - [userId]: { online: true, lastSeen: timestamp, currentRoom: roomId }

- rooms
   - [roomId]
       - presence (онлайн в комнате)
           - [userId]: { online: true, lastSeen: timestamp, roomId: roomId }
       - messages
           - [messageId]
               - data: "base64_encrypted_message"
               - from: "userId"
               - ts: 1699123456789
               - delivered: true (опционально)
               - replyTo: { id: "...", text: "base64_encrypted_reply", encrypted: true, from: "..." } (опционально)
```

---

## 🧩 Как работают фоновые уведомления и безопасность

1. **Изоляция ключей (`AndroidBridge`):** веб-интерфейс синхронизирует с нативным слоем только `userId`, `currentRoomId`, список `roomId` и названия комнат. Сами ключи шифрования (`keyBase64`) в нативную часть не передаются.
2. **Уведомления без расшифровки:** `KefirBackgroundService` слушает ветки `rooms/{roomId}/messages` и проверяет только метаданные (`from`, `ts`, `deleted`). При поступлении нового чужого сообщения выводится уведомление `• Новое сообщение` без текста переписки.
3. **Защищённый контекст WebView:** интерфейс загружается через `WebViewAssetLoader` (`https://appassets.androidplatform.net/assets/www/index.html`) с отключённым `allowFileAccess`, что обеспечивает работу `window.crypto.subtle` (AES-GCM) и изоляцию локального хранилища.

---

## ⚠️ Важные замечания

* **Отсутствие авторизации:** Любой, кто узнает `ROOM_ID` и получит ключ формата `ROOM_ID:KEY_BASE64`, сможет читать сообщения в этой комнате. Никогда не публикуйте ключи комнат в открытых источниках.
* **Debug vs Release APK:** По умолчанию GitHub Actions собирает `app-debug.apk` для быстрой установки без настройки `keystore`. Перед публикацией в Google Play или для дополнительной защиты от USB-отладки рекомендуется переключить сборку на подписанный `release`-APK.

---

## 📄 Лицензия

Проект является открытым и распространяется для образовательных целей. Вы можете свободно его модифицировать и использовать.
