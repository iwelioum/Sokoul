package com.sokoul.pc.live.sport

import com.sokoul.pc.data.L

/** Localized names used in settings and search; feed labels stay as returned by the provider. */
internal fun sportLeagueText(league: SportLeague): L = when (league) {
    SportLeague.Ligue2 -> L("Ligue 2", "Ligue 2")
    SportLeague.CoupeDeFrance -> L("Coupe de France", "Coupe de France")
    SportLeague.Conference -> L("UEFA Conference League", "Ligue Conférence")
    SportLeague.Nations -> L("UEFA Nations League", "Ligue des nations")
    SportLeague.Portugal -> L("Liga Portugal", "Liga Portugal")
    SportLeague.Top14 -> L("Top 14", "Top 14")
    SportLeague.Ligue1 -> L("Ligue 1", "Ligue 1")
    SportLeague.Premier -> L("Premier League", "Premier League")
    SportLeague.Champions -> L("UEFA Champions League", "Ligue des champions")
    SportLeague.Europa -> L("UEFA Europa League", "Ligue Europa")
    SportLeague.LaLiga -> L("LaLiga", "LaLiga")
    SportLeague.SerieA -> L("Serie A", "Serie A")
    SportLeague.Bundesliga -> L("Bundesliga", "Bundesliga")
    SportLeague.Nba -> L("NBA", "NBA")
}
