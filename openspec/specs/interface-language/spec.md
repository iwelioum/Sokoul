# interface-language Specification

## Purpose
Show the interface and the catalogue content in the viewer's language, among the supported ones, and fall back to English for anything not available in it.

## Requirements

### Requirement: Supported interface languages

Sokoul SHALL offer English, French, Spanish, German, Dutch, Italian, Portuguese, Arabic and Turkish as interface languages, plus "System". With "System", Sokoul SHALL use the system language when it is supported and English otherwise.

#### Scenario: Spanish system
- **WHEN** the system language is Spanish and the setting is "System"
- **THEN** the menus, settings and player texts are in Spanish

#### Scenario: Unsupported system language
- **WHEN** the system language is Japanese and the setting is "System"
- **THEN** the interface is in English

### Requirement: Missing translations fall back to English

Every interface text SHALL be looked up in the active language's catalogue, including texts that carry values. A text missing from that catalogue SHALL be shown in English, never left blank.

#### Scenario: Text with a value
- **WHEN** the interface is in German and the player shows that Italian audio is missing while English plays
- **THEN** the notice is the German sentence with the two language names in it

#### Scenario: Untranslated text
- **WHEN** a text has no Dutch translation and the interface is in Dutch
- **THEN** the English text is shown

### Requirement: Catalogue content in the interface language

Titles, summaries, taglines and artwork SHALL be requested in the interface language and region. Artwork SHALL prefer that language, then artwork without text, then English. An empty summary or tagline SHALL fall back to English.

#### Scenario: Italian interface
- **WHEN** the interface is in Italian and a film has an Italian summary and an Italian logo
- **THEN** its page shows the Italian title, summary and logo

#### Scenario: Summary missing in the language
- **WHEN** the interface is in Turkish and a film has no Turkish summary
- **THEN** its page shows the English summary

### Requirement: Right-to-left interface for Arabic

When the interface language is Arabic, Sokoul SHALL lay the interface out from right to left.

#### Scenario: Arabic settings
- **WHEN** the interface is in Arabic and the settings open
- **THEN** the categories and rows read from right to left and stay reachable with the remote

### Requirement: Audio follows the language without restricting it

On first use, the wanted audio languages SHALL default to the interface language, then the original. The interface language SHALL NOT restrict the audio languages the viewer can choose.

#### Scenario: First use on a Dutch system
- **WHEN** Sokoul starts for the first time on a Dutch system
- **THEN** the wanted audio is "Dutch, then original audio", and any other language can be added
