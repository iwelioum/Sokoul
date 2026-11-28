## ADDED Requirements

### Requirement: Search layout
Search SHALL show the query in Grand titre with a caret, the on-screen keyboard on the left (letters 72 dp keys, abc/123, Espace, Effacer) on remote devices only, suggestions as plain text rows, filter tabs (Tout, Films, Séries, TV en direct, Animés, Mangas) and results grouped by type in rails of the same cards as Home.

#### Scenario: Touch device
- **WHEN** search opens on a tablet
- **THEN** the system keyboard is used, the on-screen keyboard is hidden and results take the full width

### Requirement: Empty and recent states
Before typing, search SHALL show recent searches and trending titles; with no result it SHALL say so and suggest the closest spelling.

#### Scenario: No result
- **WHEN** the query "dnue" finds nothing
- **THEN** the page reads "Aucun résultat pour « dnue »" with "Essayer « dune »" as a focusable suggestion
