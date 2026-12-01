# Кефир — Android-приложение

Точная Android-копия веб-мессенджера **Кефир** со сквозным шифрованием (AES-GCM), сохранённым интерфейсом и нативным фоновым сервисом уведомлений.

## Как собрать APK на GitHub

1. Распакуйте архив и залейте все файлы (включая скрытую папку `.github`) в новый репозиторий на GitHub:
   ```bash
   git init
   git add .
   git commit -m "Initial Kefir Android app"
   git branch -M main
   git remote add origin https://github.com/<ваш-логин>/<ваш-репозиторий>.git
   git push -u origin main
   ```
2. Откройте вкладку **Actions** в репозитории на GitHub.
3. Дождитесь завершения workflow **Build Android APK** (обычно 2–3 минуты).
4. Нажмите на завершённый запуск и скачайте артефакт **kefir-messenger-apk** — внутри будет готовый `app-debug.apk` для установки на телефон.

## Как работают уведомления в фоне

- Веб-интерфейс (`app/src/main/assets/www/index.html`) через `AndroidBridge` синхронизирует список сохранённых комнат и `userId` с нативным сервисом `KefirBackgroundService`.
- Сервис работает в фоне (`ForegroundService` с тихим системным статусом) и слушает новые сообщения в Firebase Realtime Database, даже когда приложение свёрнуто или экран выключен.
- На телефонах Xiaomi (MIUI/HyperOS), Huawei, Samsung и др. для максимальной надёжности рекомендуется в настройках батареи выбрать для приложения режим **«Без ограничений»** и разрешить **Автозапуск**.
