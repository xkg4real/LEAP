package io.github.xkg4real.leap.followup

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** UI를 회전해도 진행 중인 쓰기는 한 번만 실행한다. */
internal class Tracker(application: Application) : AndroidViewModel(application) {
    private val context get() = getApplication<Application>()

    var records by mutableStateOf<List<FollowUp>?>(null)
        private set
    var saving by mutableStateOf(false)
        private set
    var loadFailed by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
    var remindersUnavailable by mutableStateOf(false)
        private set

    // 화면이 교체되는 동안 저장이 끝나도 새 화면에서 해당 기록을 연다.
    var saved by mutableStateOf<String?>(null)

    init { retry() }

    fun retry() {
        loadFailed = false
        viewModelScope.launch {
            try {
                records = withContext(Dispatchers.IO) { FollowUpStore.load(context) }
                syncReminders()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                loadFailed = true
            }
        }
    }

    fun syncReminders() {
        val snapshot = records ?: return
        viewModelScope.launch {
            val success = withContext(Dispatchers.IO) {
                runCatching { Reminders.refresh(context) }.getOrDefault(false)
            }
            if (records === snapshot) remindersUnavailable = !success
        }
    }

    fun save(record: FollowUp) {
        val current = records ?: return
        if (current.any { it.id != record.id && it.serviceId == record.serviceId &&
                it.channel == record.channel && it.requestedDay == record.requestedDay && it.dueDay == record.dueDay
            }) {
            error = "같은 결제처와 날짜로 저장한 기록이 있어요. 내 기록을 확인해 주세요."
            return
        }
        write(current.filterNot { it.id == record.id } + record, record.id)
    }

    fun delete(id: String) {
        write(records?.filterNot { it.id == id } ?: return, "")
    }

    private fun write(next: List<FollowUp>, target: String) {
        if (saving) return
        saving = true
        error = null
        viewModelScope.launch {
            try {
                remindersUnavailable = withContext(Dispatchers.IO) {
                    FollowUpStore.save(context, next)
                    !Reminders.sync(context, next)
                }
                records = next
                saved = target
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = "변경 사항을 저장하지 못했어요. 기기 잠금과 저장 공간을 확인한 뒤 다시 시도하세요."
            } finally {
                saving = false
            }
        }
    }
}
