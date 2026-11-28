# Proposal

## Why

Sokoul speaks only English and French: the interface (`L(en, fr)`, `Strings`), the catalogue requests (`fr-FR` or `en-US`), the region and the default audio preference all assume one of the two. A viewer on a Spanish, German, Dutch, Italian, Portuguese, Arabic or Turkish system gets English menus and English summaries, even though TMDB has the content in their language. The audio rework (`rework-sources-audio-start`, design D6) already lets any language be wanted for sound; the interface and the content must follow the same principle.

## What Changes

- Supported interface languages: English, French, Spanish, German, Dutch, Italian, Portuguese, Arabic, Turkish. "System" picks the system language when it is supported, English otherwise.
- Interface texts are looked up in one catalogue per language, keyed by the English text, for both `L(en, fr)` and `Strings`/`Text`. Texts with values (`$x`, `%s`) are matched as templates. Any missing text shows in English. French keeps its existing pairs.
- Catalogue content follows the interface language: TMDB `language` and `region`, images in that language first, then without text, then English; an empty summary or tagline falls back to English.
- The Language setting lists the nine languages and "System". The first-run audio preference follows the interface language (then the original), never restricting other languages.
- Arabic is drawn right to left.
- Translations for the seven new languages are delivered in `app/src/main/resources/i18n/<code>.tsv`, shared with the TV.

## Capabilities

### New Capabilities
- `interface-language`: which language the interface and the catalogue content use, how it is chosen, and how a missing translation behaves.

### Modified Capabilities

## Impact

- Code: `pc/i18n/Strings.kt`, `pc/data/RowBook.kt` (`L`), `pc/data/PcCatalog.kt`, `core/.../TmdbClient.kt` (language, images, fallback), `library/SettingsSections.kt` (`LanguagePane`), the root composition (layout direction), `desktop/data/DesktopPrefs.kt` (first-run audio).
- Resources: `app/src/main/resources/i18n/*.tsv` (shared with `tv/` through its resources source set).
- Tests: catalogue completeness per language, template matching, fallback; renders of the main screens per language.
