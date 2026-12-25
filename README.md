# Quick Search Patches

Morphe patches for [Quick Search](https://github.com/teja2495/quick-search).

## About

This repository provides custom [Morphe](https://morphe.software) patches for Quick Search (GitHub Releases APKs):

1. **Direct launch search engine apps**: Restores direct native app launching when tapping search engine icons — both without a query (launching the app directly via its launcher intent) and with a typed query (using explicit package-targeted app intents to bypass Android 12+ App Link domain verification failures, including support for patched/alternative apps and custom search engines set to Default Browser), while respecting the *"Open results in search engine app"* setting and long-press browser alternate.
2. **Redirect WhatsApp to third-party client**: Redirects Quick Search's WhatsApp contact shortcuts and typed phone-number quick-action pill to [Wupp](https://github.com/hanzalaramz/Wupp) (`com.wupp.app`) or another configured WhatsApp client package, with automatic E.164 country-code normalization for local contact numbers and an optional toggle to enable shortcuts for unsynced contacts.

### How to use these patches

Click the button below, or manually add this repo URL to Morphe Manager: `https://github.com/deltaxsingh/Quick-Search-Patches`

<a href="https://morphe.software/add-source?github=deltaxsingh/Quick-Search-Patches">
  <img src=".github/assets/add-to-morphe.svg" alt="Add to Morphe" height="48">
</a>

## 🩹 Patches list

<!-- PATCHES_START -->

<!-- Do not modify this section by hand. The patch list is generated when release.yml creates a new release.
     
     This section shows one row for each app. The details of each patch are in PATCHES.md,
     which is generated at the same time.

     If you wish to manually keep this list updated then remove the PATCHES_START and PATCHES_END 
     comment blocks entirely. -->

#### A list of your patches will automatically be shown here after your first patches release is created.

<!-- PATCHES_END -->

## 🛠️ Building locally

- Run `./gradlew buildAndroid`
- The built patches `.mpp` file is found in `patches/build/libs/patches-*.mpp`
- Patch the `.mpp` file using [Morphe Desktop](https://github.com/MorpheApp/morphe-desktop) or Morphe Manager

## 📜 License

Quick Search Patches are licensed under the [GNU General Public License v3.0](LICENSE).
