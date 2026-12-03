package com.djransom.crewsync.util

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * The Radar home card (Dec 2026): the National Weather Service radar loop for the station
 * nearest the job site. Desktop only - it's for the big screen on the office wall; phones and
 * tablets keep the compact Weather card and skip it.
 */
expect val hasRadarCard: Boolean

/** Draws the animated NWS loop at [url], re-fetching it every few minutes so it stays live. */
@Composable
expect fun RadarLoop(url: String, modifier: Modifier = Modifier)

/** NWS "standard" radar loop for a station id such as KAPX (Gaylord). */
fun radarLoopUrl(station: String) = "https://radar.weather.gov/ridge/standard/${station}_loop.gif"
