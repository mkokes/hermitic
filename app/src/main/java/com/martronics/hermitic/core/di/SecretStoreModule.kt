package com.martronics.hermitic.core.di

import android.content.Context
import com.martronics.hermitic.core.security.EncryptedPrefsSecretStore
import com.martronics.hermitic.core.security.SecretStoreFactory
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object SecretStoreModule {

    /**
     * Factory indirection so `CredentialVault` can create the Keystore-backed prefs store on an IO
     * dispatcher instead of in the main constructor (see HERM-13).
     */
    @Provides
    @Singleton
    fun provideSecretStoreFactory(@ApplicationContext context: Context): SecretStoreFactory =
        SecretStoreFactory { EncryptedPrefsSecretStore(context) }
}