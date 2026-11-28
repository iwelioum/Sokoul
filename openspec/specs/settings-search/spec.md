# settings-search Specification

## Purpose
TBD - created by archiving change settings-redesign. Update Purpose after archive.

## Requirements

### Requirement: Settings search with aliases

Settings SHALL offer a search over every visible row, matching French and English labels and recorded aliases (former names, internal names), ignoring case and accents. Exact labels SHALL rank first, then label prefixes and words, then aliases. Each result SHALL show its label and its path.

#### Scenario: Former name
- **WHEN** the viewer searches "buffer"
- **THEN** "Playback stability" is listed with its path Playback › Smoothness

#### Scenario: Technical name
- **WHEN** the viewer searches "XMLTV"
- **THEN** "TV guide offset" is listed

### Requirement: Jump to the row and back

Opening a result SHALL open its page, bring the row into view and focus it (D-pad) or mark it briefly (touch). Back SHALL return to the results with the same query, scroll position and result.

#### Scenario: Back to results
- **WHEN** the viewer opens the "buffer" result and presses Back
- **THEN** the results for "buffer" are shown with that result focused

### Requirement: Empty and no-result states

An empty query SHALL show recent settings, and a query without a match SHALL show a helpful sentence with examples rather than an empty page.

#### Scenario: No result
- **WHEN** the viewer searches "wifi"
- **THEN** a message says no setting matches and suggests other words
