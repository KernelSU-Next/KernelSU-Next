[English](README.md) | [简体中文](README_CN.md) | [繁體中文](README_TW.md) | [Türkçe](README_TR.md) | [Português (Brasil)](README_PT-BR.md) | [한국어](README_KO.md) | [Français](README_FR.md) | [Bahasa Indonesia](README_ID.md) | [Русский](README_RU.md) | [Українська](README_UA.md) | [ภาษาไทย](README_TH.md) | [Tiếng Việt](README_VI.md) | [Italiano](README_IT.md) | [Polski](README_PL.md) | [Български](README_BG.md) | [日本語](README_JA.md) | [Español](README_ES.md) | **العربية**

---

<div align="center">
  <img src="/assets/kernelsu_next.png" width="96" alt="KernelSU Next Logo">

  <h2>KernelSU Next</h2>
  <p><strong>حل صلاحيات Root قائم على النواة لأجهزة Android.</strong></p>

  <p>
    <a href="https://github.com/KernelSU-Next/KernelSU-Next/releases/latest">
      <img src="https://img.shields.io/github/v/release/KernelSU-Next/KernelSU-Next?label=Release&logo=github" alt="Latest Release">
    </a>
    <a href="https://github.com/KernelSU-Next/KernelSU-Next/releases">
      <img src="https://img.shields.io/github/downloads/KernelSU-Next/KernelSU-Next/total?label=Downloads&logo=github" alt="Total Downloads">
    </a>
    <a href="https://nightly.link/KernelSU-Next/KernelSU-Next/workflows/build-manager-ci/dev/manager">
      <img src="https://img.shields.io/badge/Nightly%20Release-gray?logo=hackthebox&logoColor=fff" alt="Nightly Build">
    </a>
    <a href="https://github.com/KernelSU-Next/KernelSU-Next/actions/workflows/build-manager-ci.yml">
      <img src="https://github.com/KernelSU-Next/KernelSU-Next/actions/workflows/build-manager-ci.yml/badge.svg" alt="Build Status">
    </a>
    <a href="https://www.gnu.org/licenses/old-licenses/gpl-2.0.en.html">
      <img src="https://img.shields.io/badge/License-GPL%20v2-orange.svg?logo=gnu" alt="License: GPL v2">
    </a>
    <a href="/LICENSE">
      <img src="https://img.shields.io/github/license/KernelSU-Next/KernelSU-Next?logo=gnu" alt="GitHub License">
    </a>
    <a title="Crowdin" target="_blank" href="https://crowdin.com/project/kernelsu-next"><img src="https://badges.crowdin.net/kernelsu-next/localized.svg"></a>
  </p>
</div>

---

## 🚀 الميزات

- توفير أمر `su` وإدارة صلاحيات Root قائمة على النواة.
- نظام وحدات (Modules) مبني على [metamodules](https://kernelsu.org/guide/metamodule.html): بنية تحتية قابلة للتوصيل (plug-in) للتعديلات دون المساس بالنظام (systemless).
- دعم مدمج لتحميل تعريفات SUSFS LKM على أجهزة GKI 2.0.
- كشف المخاطر الذي يمنع تثبيت الوحدات المشبوهة.
- دعم النسخ الاحتياطي والاستعادة للوحدات وملفات تعريف التطبيقات.
- [ملف تعريف التطبيق (App Profile)](https://kernelsu.org/guide/app-profile.html): تقييد صلاحيات Root داخل قفص.

---

## ✅ التوافقية

يدعم KernelSU Next إصدارات نواة Android من **4.4 وحتى 6.18**.

| إصدار النواة          | ملاحظات الدعم                                                            |
|----------------------|-------------------------------------------------------------------------|
| 5.10+ (GKI 2.0)      | يدعم الصور الجاهزة وLKM/KMI                                             |
| 4.19 – 5.4 (GKI 1.0) | يتطلب تضمين تعريف KernelSU داخل النواة                                 |
| < 4.14 (منتهي الدعم) | يتطلب تعريف KernelSU (الإصدار 3.18+ تجريبي وقد يحتاج إلى ترقيعات رجعية) |

**المعماريات المدعومة:** `arm64-v8a` و `x86_64`

> [!CAUTION]
> نفّذت إصدارات النواة الحديثة تغييرًا جوهريًا يتسبب في فشل KernelSU Next وربما يؤدي إلى انهيار النواة (kernel panic) على `x86_64`! راجع موقع الويب لمزيد من المعلومات!

---

## 📦 التثبيت

يرجى الرجوع إلى دليل [التثبيت](https://kernelsu-next.github.io/webpage/pages/installation.html) للحصول على تعليمات الإعداد.

---

## 🏅 المساهمة

- انتقل إلى [Crowdin](https://crowdin.com/project/kernelsu-next) لإرسال ترجمة لتطبيق المدير!
- للإبلاغ عن مشاكل أمنية، يرجى مراجعة [SECURITY.md](/SECURITY.md).

---

## 📜 الرخصة

- **مجلدا `/kernel` و`/uapi`:** [GPL-2.0-only](https://www.gnu.org/licenses/old-licenses/gpl-2.0.en.html).
  - **ترويسات `uapi` تحتوي على:** [Linux-syscall-note](https://spdx.org/licenses/Linux-syscall-note.html).
- **جميع الملفات الأخرى (باستثناء `kernel/uapi`):** [GPL-3.0-or-later](https://www.gnu.org/licenses/gpl-3.0.html).

---

## 💸 التبرعات

إذا كنت ترغب في دعم المشروع:

- **USDT (BEP20, ERC20)**: `0x0b269716dc00692676e4217e23c7f67abd5f0f3e`
- **USDT (TRC20)**: `TXu6VX8dvJLQPx4WBobjbYT5tefHTDikWo`
- **LTC**: `LMYRqRXPKAFpYncBhNS44W1iwFit14LH1u`

---

## 🙏 الشكر والتقدير

- [Kernel-Assisted Superuser](https://git.zx2c4.com/kernel-assisted-superuser/about/) – مصدر الإلهام للمفهوم
- [Magisk](https://github.com/topjohnwu/Magisk) – التنفيذ الأساسي لصلاحيات الجذر
- [Genuine](https://github.com/brevent/genuine/) – التحقق من توقيع APK v2
- [Diamorphine](https://github.com/m0nad/Diamorphine) – تقنيات rootkit
- [KernelSU](https://github.com/tiann/KernelSU) – القاعدة الأصلية التي جعلت KernelSU Next ممكنًا
- [Susfs4ksu](https://gitlab.com/simonpunk/susfs4ksu) – امتداد لإخفاء الجذر على مستوى النواة لـ KernelSU
- [Susfs4ksu-lkm](https://github.com/inforcqb/susfs4ksu-lkm) – نقل SUSFS كوحدة نواة قابلة للتحميل (LKM)
