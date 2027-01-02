package com.ftapps.remft.di

import android.content.Context
import com.ftapps.remft.BuildConfig
import com.ftapps.remft.data.bin.RecycleBin
import com.ftapps.remft.data.db.DatabaseHolder
import com.ftapps.remft.data.files.AttachmentStore
import com.ftapps.remft.data.files.FilesMaintenance
import com.ftapps.remft.data.files.FilesRepository
import com.ftapps.remft.data.files.OneDriveNames
import com.ftapps.remft.data.identity.LocalIdentityRepository
import com.ftapps.remft.data.mirror.MirrorDownloads
import com.ftapps.remft.data.notes.ExternalDocumentStore
import com.ftapps.remft.data.onedrive.MirrorSyncNow
import com.ftapps.remft.data.onedrive.OneDriveAuth
import com.ftapps.remft.data.prefs.SettingsStore
import com.ftapps.remft.ui.files.FilesEnvironment
import com.ftapps.remft.ui.share.ShareCopier
import com.ftapps.remft.ui.share.ShareInbox
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import java.io.File
import javax.inject.Provider
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object FilesModule {
    private fun attachmentsDir(context: Context): File = File(context.filesDir, "files")

    @Provides
    @Singleton
    fun recycleBin(
        @ApplicationContext context: Context,
        holder: DatabaseHolder,
        identity: LocalIdentityRepository,
        settings: SettingsStore,
    ): RecycleBin = RecycleBin(
        database = holder,
        settings = settings,
        attachmentsDir = attachmentsDir(context),
        workspaceId = identity::workspaceId,
    )

    @Provides
    @Singleton
    fun attachmentStore(
        @ApplicationContext context: Context,
        holder: DatabaseHolder,
        bin: RecycleBin,
        downloads: Provider<MirrorDownloads>,
    ): AttachmentStore = AttachmentStore(
        database = holder,
        directory = attachmentsDir(context),
        bin = bin,
        fetchMissing = { id -> downloads.get().fetchNow(id) },
        canFetch = { id -> downloads.get().isMissingButFetchable(id) },
        downloaded = flow { emitAll(downloads.get().landed) },
    )

    @Provides
    @Singleton
    fun filesRepository(
        holder: DatabaseHolder,
        identity: LocalIdentityRepository,
        bin: RecycleBin,
    ): FilesRepository = FilesRepository(
        database = holder,
        workspaceId = identity::workspaceId,
        bin = bin,
    )

    @Provides
    @Singleton
    fun shareInbox(@ApplicationContext context: Context): ShareInbox =
        ShareInbox(CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate), ShareCopier(context))

    @Provides
    @Singleton
    fun filesMaintenance(bin: RecycleBin, attachments: AttachmentStore, external: ExternalDocumentStore): FilesMaintenance =
        FilesMaintenance(bin, attachments, dropOldDrafts = { external.dropOldDrafts() })

    @Provides
    @Singleton
    fun filesEnvironment(
        attachments: AttachmentStore,
        files: FilesRepository,
        bin: RecycleBin,
        settings: SettingsStore,
        holder: DatabaseHolder,
        auth: OneDriveAuth,
        sync: MirrorSyncNow,
    ): FilesEnvironment = FilesEnvironment(
        attachments = attachments,
        files = files,
        bin = bin,
        settings = settings,
        authority = BuildConfig.FILES_AUTHORITY,
        oneDriveNames = OneDriveNames(holder, auth.connected, checkConnected = { auth.isConnected() }),
        oneDriveSync = sync,
    )
}
