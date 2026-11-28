# СвітлячОК — експериментальне підключення Smart Life

Цей пакет оновлює код після 0.1.6 на телефоні. GitHub Actions визначає фактичний номер версії; `.github/workflows/build.yml` і Secrets не змінюються. Розпакуйте в корінь репозиторію зі збереженням папок. Для першого тесту після збірки встановіть APK з Release або через вбудовану перевірку оновлень.

1. Налаштування → Моя розетка → Підключити Smart Life.
2. У Smart Life: Я → Налаштування → Обліковий запис і безпека → Код користувача. Введіть його лише в додатку.
3. Отримайте QR. Відкрийте скриншот на іншому екрані (комп’ютері), відскануйте сканером Smart Life та підтвердьте. QR діє недовго. Інтеграція експериментально використовує публічний ідентифікатор сумісності Home Assistant; Smart Life може показати цю назву. Це не офіційно зареєстрована інтеграція СвітлячОК; Tuya може відмовити в авторизації. Не надсилайте QR, токени чи код стороннім.
4. Поверніться у СвітлячОК, натисніть «Я підтвердив», виберіть розетку зі списку і натисніть «Почати моніторинг». Дозвольте сповіщення та налаштуйте фонову роботу.
5. Перевірте статус «Підключено · очікування подій», заблокуйте телефон і вимкніть/увімкніть живлення розетки. Не вимикайте роутер, якщо тестуєте саме електроживлення. Врахуйте затримку визначення статусу Tuya.

Реалізація: HTTPS device sharing API, QR, локальне шифрування сесії Android Keystore, MQTT поверх TLS, фоновий foreground service з постійним сповіщенням, повторне підключення і повторний запуск після BOOT_COMPLETED (якщо Android дозволяє). При старті і перепідключенні читається поточний статус; постійного опитування розетки немає. Керує однією обраною розеткою, не надсилає команди ввімкнення/вимкнення. Локальні сповіщення без Firebase та Telegram. За втрати зв’язку з Tuya головний екран показує невідомий стан. Події використовують мітку часу Tuya, якщо вона наявна; початковий стан і зміни, виявлені при перепідключенні, мають час перевірки. Історія і статистика можуть бути неповними за періоди без зв’язку; відтворення всіх пропущених подій не гарантується. Від’єднання видаляє локальну сесію, але не відкликає серверну авторизацію; зробіть це в Smart Life за потреби.

Перевірено синтаксичний розбір Java (JDK), XML manifest і ZIP. Не перевірено Android-компіляцію, справжню авторизацію, MQTT, час подій, фонову роботу або споживання батареї. Потрібен тест на реальному пристрої. Залежності: ZXing core 3.5.3, Eclipse Paho Java MQTT 1.2.5.

Джерела протоколу: https://github.com/tuya/tuya-device-sharing-sdk (MIT, Copyright 2023 Tuya), https://github.com/home-assistant/core/tree/dev/homeassistant/components/tuya (публічні ідентифікатори інтеграції та схема QR). Не містить паролів або приватних ключів користувача. Не вимагає окремого сервера.

MIT License

Copyright (c) 2023 Tuya

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
