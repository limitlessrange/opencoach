package dev.opencoach.mobile.api

import kotlinx.serialization.Serializable

// Mirror of ADR 0046 section 2.3 (#41): `GET` and `PUT /api/account/routes`. `on` is nullable so that an answer without it is read as no answer
// (INVALID_RESPONSE in the API function) and never as "off".

/** The answer of `/api/account/routes`: whether this server keeps the routes of this person. */
@Serializable
data class RoutesState(val on: Boolean? = null)
