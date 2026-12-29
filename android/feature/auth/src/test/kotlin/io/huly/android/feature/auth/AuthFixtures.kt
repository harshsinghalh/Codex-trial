// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.auth

import io.huly.android.core.enginebridge.Discovery
import io.huly.android.core.enginebridge.Profile
import io.huly.android.core.enginebridge.Site
import io.huly.android.core.enginebridge.Space
import kotlinx.collections.immutable.persistentListOf

internal val team = Profile("https://team.invalid/", "a", "alex@team.invalid", "https://id.team.invalid/")
internal val studio = Profile("https://studio.invalid/", "b", "alex@studio.invalid", "https://studio.invalid/id/")
internal val server = Site(team.front, team.accounts, "0.7.4", "Public certificate details")
internal val saved = Access(profiles = persistentListOf(team, studio), busy = false)
internal val picker =
    saved.copy(
        profile = team,
        spaces =
            persistentListOf(
                Space("one", "design", "Design studio", "active"),
                Space("two", "apps", "Mobile team", "active"),
                Space("three", "support", "Customer care", "active"),
            ),
    )

internal class RecordingActions : AccountActions {
    val events = mutableListOf<String>()

    override fun inspect(settings: Discovery) {
        events += "inspect ${settings.front}"
    }

    override fun authenticate(credentials: Credentials) {
        events += "${credentials.method} ${credentials.email}"
    }

    override fun authorize(
        site: Site,
        token: String,
    ) {
        events += "authorize ${site.front}"
    }

    override fun accounts() {
        events += "accounts"
    }

    override fun use(profile: Profile) {
        events += "use ${profile.account}"
    }

    override fun forget(profile: Profile) {
        events += "forget ${profile.account}"
    }

    override fun create(name: String) {
        events += "create $name"
    }

    override fun open(
        profile: Profile,
        space: Space,
    ) {
        events += "open ${profile.account} ${space.id}"
    }
}
