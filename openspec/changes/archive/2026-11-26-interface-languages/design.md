# Design

## Context

- 997 `L(` calls (809 distinct English texts, 75 with `$` templates) and 243 `Text` entries (70 with `%s`) in `pc/i18n/Strings.kt`. `L(en, fr).text()` calls `Strings.pick(en, fr)`; `tr(Text)` calls `Strings.resolve`.
- `Strings.applyLanguage(choice)` only accepts `fr`/`en` and otherwise restores the system locale; `isFrench`, `catalogLanguage` (`fr-FR`/`en-US`), `region` (`FR`/`US`) drive the rest.
- `TmdbClient.defaultLanguage` is set once from `Strings.catalogLanguage()`; details already ask for `include_image_language=<lang>,en,…,null`.
- `app/src/main/resources` is shared with `tv/` (resources and assets source sets).

## Decisions

### D1. Languages
`InterfaceLanguages`: `en, fr, es, de, nl, it, pt, ar, tr`, each with its TMDB tag (`es-ES`, `de-DE`, `nl-NL`, `it-IT`, `pt-BR`, `ar-SA`, `tr-TR`) and default region. `applyLanguage("system")` keeps the system locale when supported, else English; any supported code sets `Locale.setDefault`.

### D2. Catalogues keyed by English
`app/src/main/resources/i18n/<code>.tsv`: one line per text, `english<TAB>translation`, with `\n`/`\t` escaped. Loaded lazily per language (classloader resource, works on the JVM and Android).
- `L(en, fr).text()`: French keeps `fr`; another language looks up `en`; missing → `en`.
- `resolve(Text)`: French keeps the `french` map; another language looks up the English value; missing → English.
- Templates: a runtime text with values does not match an exact key. Catalogue keys may contain `{1}`, `{2}`… for `$x` / `%s` positions; at load each such key becomes a regex (`{n}` → `(.+?)`), tried when the exact lookup fails, and the translation's `{n}` are replaced by the captured values. `Strings.resolve(Text, args)` formats after translating, so `%s` keys become `{1}` keys at extraction.

### D3. Content
`catalogLanguage()` and `region()` come from D1. Image language order: interface language, `null` (no text), `en`. After a details response, an empty `overview`/`tagline` is fetched again with `en-US` (cached like any request).

### D4. Right to left
The root `ScaledRoot` provides `LocalLayoutDirection.Rtl` for Arabic. Absolute `offset(x = …)` placements do not mirror by themselves; each main screen is rendered in Arabic and the visible problems fixed (or recorded).

### D5. Extraction and completeness
`tools/i18n-extract.py` lists every English text (`L` pairs, `Text` values, templates normalised to `{n}`) into `app/src/main/resources/i18n/source.txt`. A test checks that every catalogue line's key is in the source and reports untranslated keys per language (missing keys are allowed, shown in English, but counted).

## Risks
- Machine-made translations need a native reader; English fallback keeps every screen usable meanwhile.
- RTL with absolute positions may leave some screens mirrored only in part.
- Longer languages (German) may overflow fixed widths; renders per language catch it.
