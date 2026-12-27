package com.example.eplmatchcenter.di

import android.content.Context
import com.example.eplmatchcenter.data.api.ApiClient
import com.example.eplmatchcenter.data.local.CacheStore
import com.example.eplmatchcenter.data.preferences.SettingsRepository
import com.example.eplmatchcenter.data.repository.MatchCenterRepository
import com.example.eplmatchcenter.domain.usecase.GetEplClubsUseCase
import com.example.eplmatchcenter.domain.usecase.GetFavoriteClubFixturesUseCase
import com.example.eplmatchcenter.domain.usecase.GetStandingsUseCase
import com.example.eplmatchcenter.domain.usecase.GetTodayFixturesUseCase
import com.example.eplmatchcenter.domain.usecase.RefreshDataUseCase

class UseCaseBundle(
    val today: GetTodayFixturesUseCase,
    val favorite: GetFavoriteClubFixturesUseCase,
    val standings: GetStandingsUseCase,
    val refresh: RefreshDataUseCase,
    val clubs: GetEplClubsUseCase,
)

/**
 * Lightweight manual dependency injection (no framework needed for this
 * project size). Initialized once in [com.example.eplmatchcenter.EplMatchCenterApp].
 */
object ServiceLocator {

    lateinit var settingsRepository: SettingsRepository
        private set
    lateinit var cacheStore: CacheStore
        private set
    lateinit var repository: MatchCenterRepository
        private set
    lateinit var useCases: UseCaseBundle
        private set

    fun init(context: Context) {
        if (::repository.isInitialized) return
        settingsRepository = SettingsRepository(context.applicationContext)
        cacheStore = CacheStore(context.applicationContext, ApiClient.gson)
        repository = MatchCenterRepository(context.applicationContext, settingsRepository, cacheStore)
        useCases = UseCaseBundle(
            today = GetTodayFixturesUseCase(repository, settingsRepository),
            favorite = GetFavoriteClubFixturesUseCase(repository, settingsRepository),
            standings = GetStandingsUseCase(repository, settingsRepository),
            refresh = RefreshDataUseCase(repository),
            clubs = GetEplClubsUseCase(repository, settingsRepository),
        )
    }
}
