package com.sokoul.pc.live.sport

import com.sokoul.pc.data.L

/** Localized names used in settings and search; feed labels stay as returned by the provider. */
internal fun sportLeagueText(league: SportLeague): L = when (league) {
    SportLeague.Ligue1 -> L("Ligue 1", "Ligue 1")
    SportLeague.Premier -> L("Premier League", "Premier League")
    SportLeague.Champions -> L("UEFA Champions League", "Ligue des champions")
    SportLeague.Europa -> L("UEFA Europa League", "Ligue Europa")
    SportLeague.LaLiga -> L("LaLiga", "LaLiga")
    SportLeague.SerieA -> L("Serie A", "Serie A")
    SportLeague.Bundesliga -> L("Bundesliga", "Bundesliga")
    SportLeague.Nba -> L("NBA", "NBA")
}
