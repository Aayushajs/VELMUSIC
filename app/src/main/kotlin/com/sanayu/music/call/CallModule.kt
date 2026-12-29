package com.sanayu.music.call

import android.content.Context
import android.os.SystemClock
import com.sanayu.music.partner.PartnerRepository
import com.sanayu.music.utils.dataStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object CallModule {
    @Provides
    @Singleton
    fun engine(@ApplicationContext context: Context) = WebRtcEngine(context)

    @Provides
    @Singleton
    fun calls(@ApplicationContext context: Context, lines: CallLines, engine: WebRtcEngine, phone: CallPhone, repository: PartnerRepository): CallManager = CallManager(
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
        wire = lines,
        medias = engine,
        host = phone,
        partner = { pair -> repository.partners.first().firstOrNull { it.id == pair && it.joined }?.let { CallPartner(pair, it.name.orEmpty(), it.avatar) } },
        clock = SystemClock::elapsedRealtime,
        wanted = { context.dataStore.data.first()[InternetCallsKey] ?: true },
    ).also { phone.manager = it }
}
