# Arvox 👻

**Telefoningga arvoh kirdi.** Bitta Android telefondan boshqa telefonlaringni bitta Wi-Fi ichida ko'rish va boshqarish.

- Server ham, akkaunt ham yo'q: telefonlar bitta Wi-Fi'da (yoki birining hotspot'ida) bo'lsa bas.
- QR bir marta skanerlanadi, keyin telefonlar o'zi ulanadi.
- Butun aloqa AES-GCM bilan shifrlanadi, QR kaliti bir martalik.
- Android 7.0 (API 24) va undan yangi.

## Ishlatish

1. Ko'rinadigan telefonda **Shu telefonni ulash** ni bos va animatsiyadagidek ruxsat ber.
2. Boshqaradigan telefonda **Telefon ushlash** ni bosib, QR'ni skanerla.
3. Dashboard'dagi telefonni bos: u to'liq ekranda ochiladi. Asboblar suzuvchi ⋯ doirada.

Kimdir ekranni ko'rayotganda bildirishnoma va chetda kichkina arvoh ko'rinib turadi. Bildirishnomadagi **O'chirish** hammani uzadi.

## APK

Release'lar chiqa boshlagach, oxirgi versiya doim shu yerda: `https://github.com/qos1mov/arvox/releases/latest/download/arvox.apk`

Release imzosi GitHub secret'lardan olinadi: `ARVOX_KEY_B64` (PKCS12, base64, alias `arvox`) va `ARVOX_KEY_PASSWORD`. Kalit repo'ga qo'yilmaydi. Kalit yo'qolsa, o'rnatilgan ilovalar yangilana olmaydi, shuning uchun nusxasini saqla.
