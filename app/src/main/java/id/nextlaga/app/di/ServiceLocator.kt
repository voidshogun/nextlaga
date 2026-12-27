package id.nextlaga.app.di

import android.content.Context
import id.nextlaga.app.data.api.ApiClient
import id.nextlaga.app.data.local.CacheStore
import id.nextlaga.app.data.preferences.SettingsRepository
import id.nextlaga.app.data.repository.MatchCenterRepository
import id.nextlaga.app.domain.usecase.GetEplClubsUseCase
import id.nextlaga.app.domain.usecase.GetFavoriteClubFixturesUseCase
import id.nextlaga.app.domain.usecase.GetFullSeasonUseCase
import id.nextlaga.app.domain.usecase.GetRivalRadarUseCase
import id.nextlaga.app.domain.usecase.GetStandingsUseCase
import id.nextlaga.app.domain.usecase.GetTodayFixturesUseCase
import id.nextlaga.app.domain.usecase.GetUpcomingFixturesUseCase
import id.nextlaga.app.domain.usecase.RefreshDataUseCase
import id.nextlaga.app.domain.usecase.SpoilerPolicy

class UseCaseBundle(
    val today: GetTodayFixturesUseCase,
    val favorite: GetFavoriteClubFixturesUseCase,
    val standings: GetStandingsUseCase,
    val refresh: RefreshDataUseCase,
    val clubs: GetEplClubsUseCase,
    val upcoming: GetUpcomingFixturesUseCase,
    val fullSeason: GetFullSeasonUseCase,
    val rivalRadar: GetRivalRadarUseCase,
    val spoilerPolicy: SpoilerPolicy,
)

/**
 * Lightweight manual dependency injection (no framework needed for this
 * project size). Initialized once in [id.nextlaga.app.NextLagaApp].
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
            upcoming = GetUpcomingFixturesUseCase(repository, settingsRepository),
            fullSeason = GetFullSeasonUseCase(repository, settingsRepository),
            rivalRadar = GetRivalRadarUseCase(repository, settingsRepository),
            spoilerPolicy = SpoilerPolicy(settingsRepository),
        )
    }
}
