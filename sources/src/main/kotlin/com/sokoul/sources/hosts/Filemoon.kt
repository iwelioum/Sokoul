package com.sokoul.sources.hosts

import okhttp3.HttpUrl

/**
 * Filemoon, now served by the "Byse" player (`filemoon.<tld>`, `bysebuho.com`, the `n1mwq.org` frame). Its playback
 * setup is only given against a browser fingerprint attestation, encrypted with it, behind a proof-of-work and an image
 * check (see HOSTS.md): Sokoul does not pass such gates, so every link is [HostFailure.Unsupported], without a request.
 * Claiming the links keeps that answer clear and immediate instead of "no extractor".
 */
class Filemoon : HostExtractor {
    override val host = "Filemoon"

    override fun handles(url: HttpUrl): Boolean = HostUrls.nameOf(url) == "filemoon" || DOMAINS.any { HostUrls.isUnder(url, it) }

    override suspend fun extract(embedUrl: HttpUrl): HostResult = HostResult.Failed(HostFailure.Unsupported)

    private companion object {
        /** The Byse player's other names, seen behind Filemoon links on 2026-11-27. */
        val DOMAINS = listOf("bysebuho.com", "n1mwq.org")
    }
}
