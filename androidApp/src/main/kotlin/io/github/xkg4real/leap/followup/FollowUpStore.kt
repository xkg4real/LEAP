package io.github.xkg4real.leap.followup

import android.content.Context

/** 소규모 수기 기록 전용. 수집 시험 파일과 공유하지 않는다. 밖으로 나가는 길은 사용자가 비밀번호로 잠가 만드는 [BackupFile]뿐이다. */
internal object FollowUpStore {
    private val file = PrivateFile("follow-ups.v1", "leap.followup.v1")

    fun load(context: Context): List<FollowUp> = read(context).records

    @Synchronized
    fun read(context: Context): Ledger {
        return file.read(context)?.let(LedgerFormat::decode) ?: Ledger(emptyList(), emptyList())
    }

    @Synchronized
    fun save(context: Context, records: List<FollowUp>) {
        write(context, read(context).copy(records = records))
    }

    // 두 창에서 편집하거나 파일이 손상돼도 예전 화면이 새 원장을 덮어쓰지 않게 한다.
    @Synchronized
    fun writeIfCurrent(context: Context, expected: Ledger, next: Ledger): Boolean {
        if (read(context) != expected) return false
        write(context, next)
        return true
    }

    /** 사용자가 백업 내용을 확인한 뒤에만 부른다. 지금 파일을 열 수 없을 때만 파일과 키를 새로 만든다. */
    @Synchronized
    fun replace(context: Context, ledger: Ledger) {
        if (runCatching { read(context) }.isFailure) {
            file.delete(context)
        }
        write(context, ledger)
        check(read(context) == ledger)
    }

    @Synchronized
    fun write(context: Context, ledger: Ledger) {
        file.write(context, LedgerFormat.encode(ledger))
    }
}
