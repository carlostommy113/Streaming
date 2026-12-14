package com.mochyy.mochymusic.ui.screens.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.stringPreferencesKey
import com.mochyy.mochymusic.BuildConfig
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.core.updater.FullVersion
import com.mochyy.mochymusic.core.updater.parseFullVersion
import com.mochyy.mochymusic.utils.rememberPreference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private const val DefaultMyMusicRepository = "https://github.com/carlostommy113/Streaming"
private val MyMusicRepositoryKey = stringPreferencesKey("myMusicUpdateRepository")
private val GitHubRepository = Regex("^https://github\\.com/([A-Za-z0-9-]+)/([A-Za-z0-9._-]+)/?$")

private data class ReleaseInfo(val version: String, val pageUrl: String, val apkUrl: String?)

private sealed interface CheckResult {
    data object Idle : CheckResult
    data object Checking : CheckResult
    data class Current(val version: String) : CheckResult
    data class Available(val release: ReleaseInfo) : CheckResult
    data class Error(val message: String) : CheckResult
}

@Composable
internal fun MyMusicUpdateDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val (savedRepository, saveRepository) = rememberPreference(MyMusicRepositoryKey, DefaultMyMusicRepository)
    var repository by remember(savedRepository) { mutableStateOf(savedRepository) }
    var result by remember { mutableStateOf<CheckResult>(CheckResult.Idle) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.my_music_updates_title)) },
        text = {
            Column {
                Text(stringResource(R.string.my_music_installed_version, BuildConfig.VERSION_NAME))
                OutlinedTextField(
                    value = repository,
                    onValueChange = { repository = it; result = CheckResult.Idle },
                    label = { Text(stringResource(R.string.my_music_repository_label)) },
                    placeholder = { Text("https://github.com/usuario/repositorio") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                )
                Text(
                    text = when (val state = result) {
                        CheckResult.Idle -> stringResource(R.string.my_music_updates_hint)
                        CheckResult.Checking -> stringResource(R.string.my_music_checking)
                        is CheckResult.Current -> stringResource(R.string.my_music_current, state.version)
                        is CheckResult.Available -> stringResource(R.string.my_music_update_available, state.release.version)
                        is CheckResult.Error -> state.message
                    },
                    modifier = Modifier.padding(top = 12.dp),
                )
                val available = result as? CheckResult.Available
                if (available != null) {
                    Button(
                        onClick = {
                            val url = available.release.apkUrl ?: available.release.pageUrl
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                        },
                        modifier = Modifier.padding(top = 12.dp),
                    ) {
                        Text(stringResource(
                            if (available.release.apkUrl != null) R.string.my_music_download_apk
                            else R.string.my_music_open_release
                        ))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = result !is CheckResult.Checking,
                onClick = {
                    val match = GitHubRepository.matchEntire(repository.trim())
                    if (match == null || match.groupValues[1].equals("realidkroo", ignoreCase = true)) {
                        result = CheckResult.Error(context.getString(R.string.my_music_repository_invalid))
                        return@TextButton
                    }
                    val normalized = "https://github.com/${match.groupValues[1]}/${match.groupValues[2]}"
                    repository = normalized
                    saveRepository(normalized)
                    result = CheckResult.Checking
                    scope.launch {
                        result = runCatching { fetchRelease(normalized) }
                            .fold(
                                onSuccess = { release ->
                                    if (parseFullVersion(release.version) > installedStreamingVersion()) {
                                        CheckResult.Available(release)
                                    } else {
                                        CheckResult.Current(release.version)
                                    }
                                },
                                onFailure = { CheckResult.Error(context.getString(R.string.my_music_check_failed)) },
                            )
                    }
                },
            ) { Text(stringResource(R.string.my_music_check_now)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
        },
    )
}

private fun installedStreamingVersion(): FullVersion {
    val installed = parseFullVersion(BuildConfig.VERSION_NAME)
    // The first Streaming release reused Mochy's 10.1.0 package version; treat it as Streaming 1.0.
    return if (installed.major == 10 && installed.minor == 1 && installed.patch == 0) {
        FullVersion(major = 1, minor = 0)
    } else {
        installed
    }
}

private suspend fun fetchRelease(repository: String): ReleaseInfo = withContext(Dispatchers.IO) {
    val match = requireNotNull(GitHubRepository.matchEntire(repository))
    val owner = match.groupValues[1]
    val repo = match.groupValues[2]
    val connection = (URL("https://api.github.com/repos/$owner/$repo/releases/latest").openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000
        readTimeout = 10_000
        setRequestProperty("Accept", "application/vnd.github+json")
        setRequestProperty("User-Agent", "My-Music-Android")
    }
    try {
        if (connection.responseCode != HttpURLConnection.HTTP_OK) error("No release")
        val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        val tag = json.getString("tag_name")
        require(Regex("^[vV]?\\d+\\.\\d+(?:\\.\\d+)?(?:\\.\\d+)?$").matches(tag)) {
            "Invalid version"
        }
        val expectedPage = "https://github.com/$owner/$repo/releases/tag/"
        val page = json.optString("html_url").takeIf { it.startsWith(expectedPage) }
            ?: "$repository/releases/latest"
        val assets = json.getJSONArray("assets")
        val apk = (0 until assets.length())
            .map { assets.getJSONObject(it) }
            .firstOrNull { it.optString("name").endsWith(".apk", ignoreCase = true) }
            ?.optString("browser_download_url")
            ?.takeIf { it.startsWith("https://github.com/$owner/$repo/releases/download/") }
        ReleaseInfo(tag, page, apk)
    } finally {
        connection.disconnect()
    }
}
