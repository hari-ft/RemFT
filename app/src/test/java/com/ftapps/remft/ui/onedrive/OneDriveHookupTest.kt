package com.ftapps.remft.ui.onedrive

import android.content.Intent
import android.os.Looper
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ftapps.remft.data.db.DatabaseHolder
import com.ftapps.remft.data.mirror.FakeRemote
import com.ftapps.remft.data.mirror.FileMirror
import com.ftapps.remft.data.mirror.MirrorDownloads
import com.ftapps.remft.data.mirror.SupportMirrorSql
import com.ftapps.remft.data.onedrive.AccountCheckedMirror
import com.ftapps.remft.data.onedrive.AutoBackupTurn
import com.ftapps.remft.data.onedrive.BackupWake
import com.ftapps.remft.data.onedrive.GraphClient
import com.ftapps.remft.data.onedrive.MirrorSyncNow
import com.ftapps.remft.data.onedrive.OneDriveAccountCheck
import com.ftapps.remft.data.onedrive.OneDriveAuth
import com.ftapps.remft.data.onedrive.OneDriveGrant
import com.ftapps.remft.data.onedrive.OneDriveRig
import com.ftapps.remft.data.onedrive.OneDriveSignIn
import com.ftapps.remft.data.onedrive.OneDriveTriggers
import com.ftapps.remft.data.onedrive.WakeBooker
import com.ftapps.remft.domain.backup.BackupLog
import com.ftapps.remft.domain.backup.lock.WorkLockNames
import com.ftapps.remft.domain.backup.lock.WorkLocks
import com.ftapps.remft.domain.backup.mirror.MirrorState
import com.ftapps.remft.domain.settings.SettingKey
import com.ftapps.remft.domain.settings.SettingKeys
import com.ftapps.remft.testing.TestDatabases
import com.ftapps.remft.testing.VoiceRegistry
import com.ftapps.remft.ui.theme.RemftTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.Duration

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h1800dp")
class OneDriveHookupTest {
    @get:Rule
    val compose = createComposeRule()

    private val server = MockWebServer()
    private val rig = OneDriveRig()
    private val remote = FakeRemote()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val locks = WorkLocks(File(rig.root, "locks"), 4242L)
    private val filesDir = File(rig.root, "files")
    private val holder = DatabaseHolder(ApplicationProvider.getApplicationContext(), File(rig.root, "remft.sqlite"))
    private val browser = VoiceRegistry()
    private lateinit var viewModel: AutoBackupViewModel

    private var showing by mutableStateOf(true)

    @Before
    fun setUp() {
        server.start()
        TestDatabases.create(holder.file) {
            it.execSQL("INSERT INTO tasks (id, workspace_id, title) VALUES ('T1', 'WS', 'Pay rent')")
            it.execSQL(
                "INSERT INTO file_rows (id, workspace_id, target_type, target_id, name, mime, size_bytes, local_path) VALUES " +
                    "('F1', 'WS', 'task', 'T1', 'receipt.png', 'image/png', 4, '01F1.png'), " +
                    "('F2', 'WS', 'workspace', 'WS', 'manual.txt', 'text/plain', 6, '01F2.txt')",
            )
        }
        filesDir.mkdirs()
        File(filesDir, "01F1.png").writeBytes(byteArrayOf(1, 2, 3, 4))
        File(filesDir, "01F2.txt").writeBytes("manual".toByteArray())
    }

    @After
    fun tearDown() {
        showing = false
        runCatching { compose.waitForIdle() }
        if (::viewModel.isInitialized) viewModel.viewModelScope.cancel()
        scope.cancel()
        holder.close()
        server.shutdown()
        rig.close()
    }

    private fun open(mirrorDelay: Duration) {
        val auth = rig.auth()
        val mirror = FileMirror(
            SupportMirrorSql { holder.db.openHelper.writableDatabase },
            remote,
            filesDir,
            rig.store,
            clock = { rig.now },
            log = BackupLog.None,
        )
        val graph = GraphClient(auth, rig.http, baseUrl = server.url("/v1.0").toString(), sleeper = { }, log = BackupLog.None)
        val account = OneDriveAccountCheck(rig.store, { graph.accountName() }, { mirror.adoptAccount(it, previous = null) }, BackupLog.None)
        val turn = AutoBackupTurn(
            store = rig.store,
            auth = auth,
            mirror = AccountCheckedMirror(account, mirror),
            runner = { throw IllegalStateException("no backup here") },
            wake = BackupWake(rig.store, WakeBooker { }, log = BackupLog.None),
            locks = { locks },
            restoring = { false },
            clock = { rig.now },
            log = BackupLog.None,
        )
        val downloads = MirrorDownloads(mirror, auth, rig.store, { locks }, scope, startDelay = Duration.ZERO, backoff = listOf(Duration.ofHours(1)), log = BackupLog.None)
        val signIn = object : OneDriveSignIn {
            override fun intent(loginHint: String?): Intent = Intent("sign-in")

            override suspend fun complete(data: Intent?): OneDriveGrant = OneDriveGrant("ACCESS", "REFRESH", rig.now.plus(Duration.ofHours(1)))
        }
        viewModel = AutoBackupViewModel(
            store = rig.store,
            auth = auth,
            account = account,
            signIn = signIn,
            turn = turn,
            mirror = mirror,
            downloads = downloads,
            triggers = OneDriveTriggers(rig.store, auth, turn, downloads, holder, { locks }, File(rig.root, "cache"), mirrorDelay),
            sync = MirrorSyncNow(rig.store, auth, turn, mirror, downloads, scope, log = BackupLog.None),
        )
        compose.setContent {
            RemftTheme {
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides browser.owner) {
                    if (showing) AutoBackupScreen(onBack = {}, viewModel = viewModel)
                }
            }
        }
    }

    private fun waitFor(condition: () -> Boolean) = compose.waitUntil(15_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    private fun tap(tag: String) {
        waitFor { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag(tag).performClick()
    }

    private fun setting(key: SettingKey): String? = runBlocking { rig.store.get(key.name) }

    private fun save(key: SettingKey, value: String) = runBlocking { rig.store.set(key.name, value) }

    private fun signedInAs(account: String) = server.enqueue(
        MockResponse().setResponseCode(200).setHeader("Content-Type", "application/json").setBody("""{"mail":"$account"}"""),
    )

    private fun accountRequestFails() = server.enqueue(MockResponse().setResponseCode(403))

    private fun confirmedAs(account: String) {
        save(SettingKeys.OneDriveAccount, account)
        save(SettingKeys.OneDriveAccountChecked, account)
    }

    private fun bothFilesAreInTheOneDriveOf(account: String) {
        confirmedAs(account)
        save(SettingKeys.MirrorAccount, account)
        holder.db.openHelper.writableDatabase.execSQL(
            "INSERT INTO file_mirrors (local_path, sha256, size_bytes, state, remote_path, item_id, attempts) VALUES " +
                "('01F1.png', 'h1', 4, '${MirrorState.MIRRORED}', '$RECEIPT_PATH', 'OLD-1', 0), " +
                "('01F2.txt', 'h2', 6, '${MirrorState.MIRRORED}', '$MANUAL_PATH', 'OLD-2', 0)",
        )
    }

    private fun mirrorRows(): List<Pair<String, String?>> {
        val rows = ArrayList<Pair<String, String?>>()
        holder.db.openHelper.readableDatabase.query("SELECT state, item_id FROM file_mirrors ORDER BY local_path").use { cursor ->
            while (cursor.moveToNext()) rows += cursor.getString(0) to cursor.getString(1)
        }
        return rows
    }

    @Test
    fun turningSyncOnUploadsTheFilesWithoutAnotherTap() {
        rig.tokens.write("REFRESH")
        confirmedAs("first@example.com")
        open(mirrorDelay = SOON)
        tap("auto-backup-onedrive-switch")
        waitFor { setting(SettingKeys.MirrorLastSync) != null }
        assertEquals(OneDriveAuth.TRUE, setting(SettingKeys.OneDriveOn))
        assertEquals(listOf(RECEIPT_PATH, MANUAL_PATH), remote.puts.sorted())
        assertEquals(listOf(MirrorState.MIRRORED, MirrorState.MIRRORED), mirrorRows().map { it.first })
        assertTrue(remote.deletes.isEmpty())
        assertEquals(0, server.requestCount)
    }

    @Test
    fun anUnknownAccountHoldsTheMirrorUntilOneDriveSaysWhoItIs() {
        bothFilesAreInTheOneDriveOf("first@example.com")
        accountRequestFails()
        accountRequestFails()
        open(mirrorDelay = SOON)
        tap("auto-backup-onedrive-connect")
        waitFor { server.requestCount == 2 && !locks.isHeld(WorkLockNames.ONEDRIVE_WORK) }
        assertEquals(OneDriveAuth.TRUE, setting(SettingKeys.OneDriveOn))
        assertNull(setting(SettingKeys.OneDriveAccount))
        assertNull(setting(SettingKeys.MirrorLastSync))
        assertEquals(listOf(MirrorState.MIRRORED to "OLD-1", MirrorState.MIRRORED to "OLD-2"), mirrorRows())
        assertTrue(remote.puts.isEmpty())
        assertEquals(0, remote.moveCalls)
        signedInAs("second@example.com")
        viewModel.syncNow()
        waitFor { setting(SettingKeys.MirrorLastSync) != null }
        assertEquals("second@example.com", setting(SettingKeys.OneDriveAccount))
        assertEquals("second@example.com", setting(SettingKeys.MirrorAccount))
        assertEquals(listOf(RECEIPT_PATH, MANUAL_PATH), remote.puts.sorted())
        assertTrue(mirrorRows().none { it.second == null || it.second!!.startsWith("OLD-") })
        assertTrue(remote.deletes.isEmpty())
    }

    @Test
    fun signingInToADifferentAccountForgetsWhereTheOldAccountKeptTheFiles() {
        bothFilesAreInTheOneDriveOf("first@example.com")
        signedInAs("second@example.com")
        open(mirrorDelay = NEVER)
        tap("auto-backup-onedrive-connect")
        waitFor { setting(SettingKeys.OneDriveOn) == OneDriveAuth.TRUE }
        assertEquals(1, browser.launched.size)
        assertEquals("second@example.com", setting(SettingKeys.MirrorAccount))
        assertEquals("second@example.com", setting(SettingKeys.OneDriveAccount))
        assertEquals(listOf(MirrorState.FAILED to null, MirrorState.FAILED to null), mirrorRows())
        assertTrue(remote.puts.isEmpty())
        assertTrue(remote.deletes.isEmpty())
    }

    @Test
    fun signingInToTheSameAccountKeepsWhereTheFilesAre() {
        bothFilesAreInTheOneDriveOf("first@example.com")
        signedInAs("First@example.com")
        open(mirrorDelay = NEVER)
        tap("auto-backup-onedrive-connect")
        waitFor { setting(SettingKeys.OneDriveOn) == OneDriveAuth.TRUE }
        assertEquals("First@example.com", setting(SettingKeys.MirrorAccount))
        assertEquals(listOf(MirrorState.MIRRORED to "OLD-1", MirrorState.MIRRORED to "OLD-2"), mirrorRows())
        assertTrue(remote.deletes.isEmpty())
    }

    @Test
    fun signingInToADifferentAccountUploadsTheFilesThere() {
        bothFilesAreInTheOneDriveOf("first@example.com")
        signedInAs("second@example.com")
        open(mirrorDelay = SOON)
        tap("auto-backup-onedrive-connect")
        waitFor { setting(SettingKeys.MirrorLastSync) != null }
        assertEquals(listOf(RECEIPT_PATH, MANUAL_PATH), remote.puts.sorted())
        assertEquals(listOf(MirrorState.MIRRORED, MirrorState.MIRRORED), mirrorRows().map { it.first })
        assertTrue(mirrorRows().none { it.second == null || it.second!!.startsWith("OLD-") })
        assertTrue(remote.deletes.isEmpty())
    }

    private companion object {
        const val RECEIPT_PATH = "Files/Tasks/Pay rent/receipt (F1).png"
        const val MANUAL_PATH = "Files/manual (F2).txt"
        val SOON: Duration = Duration.ofMillis(50)
        val NEVER: Duration = Duration.ofHours(1)
    }
}
