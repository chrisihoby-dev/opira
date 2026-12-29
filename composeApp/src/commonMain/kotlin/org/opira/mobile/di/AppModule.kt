package org.opira.mobile.di

import org.koin.core.module.dsl.singleOf
import org.koin.core.module.dsl.viewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module
import org.opira.book.application.ports.outbound.book.BookDetailsFetcher
import org.opira.book.application.ports.outbound.book.BooksPaginatedSearcher
import org.opira.common.adapters.outbound.book.BookSearchRepository
import org.opira.common.adapters.outbound.user.UserRepository
import org.opira.common.module.AppConfig
import org.opira.common.module.authModule
import org.opira.common.module.servicesModule
import org.opira.mobile.navigation.DeepLinkManager
import org.opira.mobile.platform.platformPreferenceModule
import org.opira.mobile.presentation.AccountViewModel
import org.opira.mobile.presentation.BookDetailViewModel
import org.opira.mobile.presentation.BookSearchViewModel
import org.opira.mobile.presentation.EditProfileViewModel
import org.opira.mobile.presentation.HomeViewModel
import org.opira.mobile.presentation.LoginViewModel
import org.opira.mobile.presentation.NotificationsViewModel
import org.opira.mobile.presentation.SettingsViewModel
import org.opira.mobile.presentation.SignupViewModel
import org.opira.mobile.services.ProfilePictureUploader
import org.opira.mobile.theme.ThemeManager
import org.opira.user.application.ports.outbound.auth.EmailUniquenessChecker
import org.opira.user.application.ports.outbound.auth.UsernameUniquenessChecker

val appModule = module {
    includes(platformPreferenceModule)
    includes(authModule)
    includes(servicesModule)
    singleOf(::ThemeManager)
    singleOf(::ProfilePictureUploader)
    singleOf(::DeepLinkManager)
    single { EmailUniquenessChecker(get<UserRepository>()::doesEmailExist) }
    single { UsernameUniquenessChecker(get<UserRepository>()::doesUsernameExist) }
    single { BooksPaginatedSearcher(get<BookSearchRepository>()::search) }
    single { BookDetailsFetcher(get<BookSearchRepository>()::getBookById) }

    viewModelOf(::HomeViewModel)
    viewModelOf(::NotificationsViewModel)
    viewModel {
        SettingsViewModel(
            sessionManager = get(),
            pushTokenManager = get(),
            themeManager = get(),
            appVersion = get<AppConfig>().appVersion,
        )
    }
    viewModelOf(::AccountViewModel)
    viewModelOf(::EditProfileViewModel)
    viewModel { LoginViewModel(googleSignInEnabled = get<AppConfig>().googleSignInEnabled, loginUseCase = get()) }
    viewModel {
        SignupViewModel(
            signupHandler = get(),
            loginUseCase = get(),
            emailUniquenessChecker = get(),
            usernameUniquenessChecker = get(),
            mailCatcherFinder = get(),
            googleSignInEnabled = get<AppConfig>().googleSignInEnabled,
        )
    }
    viewModelOf(::BookSearchViewModel)
    viewModelOf(::BookDetailViewModel)
}
