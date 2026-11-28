# startup-permissions Specification

## Purpose
TBD - created by archiving change startup-permissions. Update Purpose after archive.

## Requirements

### Requirement: Permissions come before the intro
The app SHALL show the permissions screen before the splash when a needed permission is missing.

#### Scenario: Fresh install on Google TV
- GIVEN neither permission is granted
- THEN the first screen lists both; Continuer stays off until "install apps" is granted; then the intro plays

#### Scenario: Optional one skipped
- GIVEN install granted, alarms skipped once
- THEN the next launch goes straight to the intro
