package com.sanayu.music.call

import androidx.datastore.preferences.core.booleanPreferencesKey

/** Calls over the internet. When off there is nothing to call with, and nobody who calls makes this phone ring. */
val InternetCallsKey = booleanPreferencesKey("internetCalls")
