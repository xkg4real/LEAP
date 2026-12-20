package io.github.xkg4real.leap

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModelProvider
import io.github.xkg4real.leap.followup.CollectionLab
import io.github.xkg4real.leap.followup.FollowUpApp
import io.github.xkg4real.leap.followup.Reminders
import io.github.xkg4real.leap.followup.Tracker

/**
 * 기본 화면은 수기 해지 관리다. 수집 시험은 사용자가 디버그 화면을 선택했을 때만 연다.
 */
class MainActivity : ComponentActivity() {

    /** 화면이 다시 앞으로 올 때마다 올라갑니다. 설정에서 돌아왔을 때 허용 상태를 다시 읽기 위해서입니다. */
    private var resumeCount by mutableIntStateOf(0)

    private val tracker by viewModels<Tracker> { ViewModelProvider.AndroidViewModelFactory(application) }
    private var reminderOpened by mutableIntStateOf(0)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Reminders.SHOW_FOLLOW_UPS) reminderOpened++
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null && intent.action == Reminders.SHOW_FOLLOW_UPS) reminderOpened++
        setContent {
            FollowUpApp(tracker, resumeCount, reminderOpened, application as? CollectionLab)
        }
    }

    override fun onResume() {
        super.onResume()
        resumeCount++
    }
}
