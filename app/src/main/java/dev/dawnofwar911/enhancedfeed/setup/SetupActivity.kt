/*
 * Copyright (C) 2026 dawnofwar911
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package dev.dawnofwar911.enhancedfeed.setup

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import dev.dawnofwar911.enhancedfeed.FeedSettingsActivity
import dev.dawnofwar911.enhancedfeed.ui.FeedTheme

/**
 * The first-run setup ([SetupScreen]): opens by itself on a fresh install's first launch of the
 * reader (FirstRun), and from About › Help › Run setup again. Finishing, skipping or backing out all
 * count as done, so it never opens by itself again.
 */
class SetupActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            FeedTheme(dark = isSystemInDarkTheme()) {
                SetupScreen(onFinish = {
                    SetupPrefs.markSetupDone(this)
                    finish()
                })
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Permissions and the home app change in system screens: the steps re-read them.
        FeedSettingsActivity.resumes.value++
    }

    override fun onPause() {
        if (isFinishing) SetupPrefs.markSetupDone(this)
        super.onPause()
    }

    companion object {
        fun intent(context: Context): Intent = Intent(context, SetupActivity::class.java)
    }
}
