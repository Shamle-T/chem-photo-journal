package com.shamle.chemphotojournal

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.shamle.chemphotojournal.ui.nav.AppRoot
import com.shamle.chemphotojournal.ui.theme.ChemPhotoJournalTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { ChemPhotoJournalTheme { AppRoot() } }
    }
}
