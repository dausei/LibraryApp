package kz.kbtu.library.ui.viewmodel

import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kz.kbtu.library.AppContainer
import kz.kbtu.library.LibraryApplication

// Tells Android how to create each ViewModel with its dependencies
object AppViewModelProvider {
    val Factory = viewModelFactory {
        initializer {
            val c = container()
            CatalogViewModel(c.libraryRepository, c.favoritesRepository, c.authRepository.authState, c.messenger)
        }
        initializer {
            val c = container()
            ItemDetailViewModel(
                c.libraryRepository, c.favoritesRepository, c.authRepository.authState, c.messenger, createSavedStateHandle()
            )
        }
        initializer {
            val c = container()
            ItemFormViewModel(c.libraryRepository, c.messenger, createSavedStateHandle())
        }
        initializer {
            val c = container()
            MembersViewModel(c.libraryRepository, c.messenger)
        }
        initializer {
            val c = container()
            LoansViewModel(c.libraryRepository, c.messenger)
        }
        initializer {
            val c = container()
            StatsViewModel(c.libraryRepository, c.authRepository.authState)
        }
        initializer {
            val c = container()
            DiscoverViewModel(c.bookSearchRepository, c.libraryRepository, c.authRepository.authState)
        }
        initializer {
            val c = container()
            LoginViewModel(c.authRepository)
        }
        initializer {
            val c = container()
            RegisterViewModel(c.authRepository)
        }
        initializer {
            val c = container()
            ProfileViewModel(
                c.authRepository, c.favoritesRepository, c.reminderSettings, c.workScheduler, c.messenger
            )
        }
    }
}

private fun CreationExtras.container(): AppContainer =
    (this[AndroidViewModelFactory.APPLICATION_KEY] as LibraryApplication).container
