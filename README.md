# Lahzam — Android ilovasi

[app.lahzam.uz](https://app.lahzam.uz) uchun Android ilova. Ilova saytni ochadi, shuning uchun saytdagi har bir yangilanish ilovaga o‘zi tushadi.

**Yuklab olish:** https://github.com/Abdullohonly/lahzamapk/releases/latest/download/Lahzam.apk

## Nimalar ishlaydi
- Kamera (Juft lahza, rasm va video olish) va mikrofon (ovozli xabar): Android’ning o‘z ruxsat oynasi chiqadi
- Rasm va video yuklash (galereya yoki kamera), bir nechta fayl tanlash
- Rasm/videoni galereyaga saqlash (Pictures/Lahzam, Movies/Lahzam), ulashish oynasi
- Orqaga tugmasi sahifalar bo‘yicha qaytadi, tashqi havolalar brauzerda ochiladi
- Google bilan kirish, app.lahzam.uz havolalari ilovada ochiladi
- Internet uzilsa — “Qayta urinish” ekrani, ulanganda o‘zi qayta ochiladi
- Ilovaning o‘zi yangilansa, ochilganda “Yangi versiya” oynasi chiqadi

## Qanday yig‘iladi
`main` ga har push qilinganda GitHub Actions APK yig‘adi va Releases’ga `Lahzam.apk` qilib joylaydi (versiya: `1.0.<run raqami>`).

### Doimiy imzo kaliti (bir marta)
Repo → Settings → Secrets and variables → Actions → New repository secret:

| Nomi | Qiymati |
|---|---|
| `LAHZAM_KEYSTORE_BASE64` | keystore fayli base64 ko‘rinishida |
| `LAHZAM_KEYSTORE_PASSWORD` | keystore paroli |
| `LAHZAM_KEY_ALIAS` | `lahzam` |
| `LAHZAM_KEY_PASSWORD` | kalit paroli (odatda keystore paroli bilan bir xil) |

Mac’da kalit yaratish:
```
keytool -genkeypair -v -keystore lahzam.jks -alias lahzam -keyalg RSA -keysize 2048 -validity 10000
base64 -i lahzam.jks | pbcopy
```
`lahzam.jks` faylini va parolni xavfsiz joyda saqlang: kalit yo‘qolsa, keyingi APK eskisi ustiga o‘rnatilmaydi.
Secret bo‘lmasa, APK vaqtinchalik kalit bilan imzolanadi.
