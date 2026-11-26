# Swipe Gallery

<img src="docs/icon.png" width="160">

Android-приложение для разбора галереи в стиле Tinder.

- **Свайп**: выбираешь папку → влево оставить, вправо удалить, вверх ❤ в избранное, вниз — поделиться (Telegram, WhatsApp…). Есть отмена последнего действия.
- **Копии**: поиск точных копий (MD5) и похожих фото (dHash), лишние удаляются одной кнопкой.
- **Удалённые**: системная корзина Android (~30 дней) — восстановить или стереть навсегда.
- Уже разобранные фото больше не предлагаются.

Kotlin + Jetpack Compose, minSdk 30 (Android 11+).

## Сборка

```bash
echo "sdk.dir=/путь/к/android-sdk" > local.properties
gradle assembleRelease
```

APK: `app/build/outputs/apk/release/app-release.apk`.
