# Arvox 👻

**Telefoningga arvoh kirdi.** Bitta Android telefondan ikkinchisini Wi-Fi orqali ko'rish va boshqarish.

- Server ham, akkaunt ham yo'q: ikkala telefon bitta Wi-Fi'da (yoki birining hotspot'ida) bo'lsa bas.
- QR ichida bir martalik kalit bor, butun aloqa AES-GCM bilan shifrlanadi.
- Android 7.0 (API 24) va undan yangi.

## Ishlatish

1. Ko'rsatiladigan telefonda **Ulashish** ni bos, ekran ulashishga ruxsat ber.
2. Boshqariladigan bo'lsin desang, Arvox'ni **Maxsus imkoniyatlar** (Accessibility) da yoq.
3. Ikkinchi telefonda **Boshqarish** ni bosib, QR'ni skanerla.

Ekran ulashilayotganda bildirishnoma doim ko'rinib turadi, **To'xtatish** bilan istalgan payt uziladi.

## APK

Har `main` push'dan keyin GitHub Actions testlardan o'tgan APK'ni **Releases** ga qo'yadi.

`signing/test.p12.b64` faqat sinov imzosi. Repo'ni ochiq qilishdan oldin uni maxfiy kalitga almashtirish kerak.
