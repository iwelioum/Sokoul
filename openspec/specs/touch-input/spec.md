# touch-input Specification

## Purpose
TBD - created by archiving change settings-redesign. Update Purpose after archive.

## Requirements

### Requirement: Touch never leaves a highlight

A shared focusable row SHALL show a touch press only while the finger is down. Releasing, cancelling or starting a scroll SHALL remove it, and no row SHALL stay highlighted after a touch gesture ends.

#### Scenario: Two taps and a scroll on the tablet
- **WHEN** the viewer taps row A, taps row B, then scrolls the list and taps row C
- **THEN** after the last release at most the row that took focus by keyboard or remote is highlighted, and no row is lit by the touches

### Requirement: Mouse hover remains

A mouse or stylus pointer SHALL still highlight the row under it on screens that use hover-only highlighting, and leaving the row SHALL remove the highlight.

#### Scenario: Mouse moves across rows
- **WHEN** a mouse pointer enters row A then moves to row B
- **THEN** row A is no longer highlighted and row B is

### Requirement: Touch does not switch to mouse mode

A touch SHALL NOT mark the last input as a mouse, so keyboard and remote navigation keep their behaviour after a touch.

#### Scenario: Remote after a tap
- **WHEN** the viewer taps a row and then presses Down on a remote or keyboard
- **THEN** focus moves to the next row as it does without a prior tap
