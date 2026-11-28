# settings-navigation Specification

## Purpose
TBD - created by archiving change settings-redesign. Update Purpose after archive.

## Requirements

### Requirement: Two families of settings

Settings SHALL group their pages under "For this profile" (Profile, Playback, Languages and subtitles, Display) and "For this device" (Content sources, Live TV, Interface language, Tools and maintenance). A row SHALL appear under the family that matches where its value is stored.

#### Scenario: Opening Settings
- **WHEN** the viewer opens Settings
- **THEN** the title, the current profile, the search field and both families with their eight categories are shown, and the first page opens in the panel

### Requirement: One navigation stack with breadcrumbs

Pages and sub-pages SHALL open inside the settings panel while the category column and header stay in place. Back SHALL close the frontmost element (open list, sheet), then pop one level, and a sub-page SHALL show its breadcrumb.

#### Scenario: Back from a sub-page
- **WHEN** the viewer opens Languages and subtitles › Audio languages and presses Back
- **THEN** the Languages and subtitles page is shown with focus on the "Audio languages" row

### Requirement: Adaptive layout

Settings SHALL show two panes when the window fits labels and values at reference size, and on a portrait tablet SHALL show the category index then push the page full width with a visible back control, preserving the page and position on rotation.

#### Scenario: Rotation on the tablet
- **WHEN** a page is open in landscape and the tablet is turned to portrait
- **THEN** the same page is shown pushed full width at the same row

### Requirement: Choices open an anchored list

A choice row SHALL show its value and open a list anchored to it with focus on the saved value. Validating SHALL apply one change and close the list, and Back SHALL close it without change and restore focus on the row.

#### Scenario: Cancel a choice
- **WHEN** the viewer opens "Maximum quality", moves to 720p and presses Back
- **THEN** the value stays 1080p and focus is on the "Maximum quality" row

### Requirement: Reorderable priorities

Audio languages, source priority and hoster priority SHALL be ordered lists with Move up and Move down actions available to D-pad and touch. Focus SHALL follow the moved item, and the new order SHALL persist.

#### Scenario: Move a hoster up
- **WHEN** the viewer moves "voe" from third to second place and reopens the page
- **THEN** "voe" is second and was focused during the move

### Requirement: Live TV settings in Settings

The TV page gear SHALL open Settings › Live TV, and Back from there SHALL return to the TV page with its selection. Live preview SHALL be set in one place only.

#### Scenario: Gear on the TV page
- **WHEN** the viewer presses the gear on the TV page, changes the guide offset and presses Back
- **THEN** the TV page is shown with the same channel selected and the guide shifted
