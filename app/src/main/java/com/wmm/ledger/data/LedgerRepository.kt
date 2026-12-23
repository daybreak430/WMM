package com.wmm.ledger.data

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

class LedgerRepository(context: Context) {
    private val app = context.applicationContext
    val secrets = Secrets(app)
    private val modelClient = ModelClient()
    private val restoreCount = AtomicLong()
    private val database: LedgerDatabase by lazy {
        System.loadLibrary("sqlcipher")
        val key = secrets.databaseKey(!app.getDatabasePath(DATABASE_NAME).exists())
        Room.databaseBuilder(app, LedgerDatabase::class.java, DATABASE_NAME)
            .openHelperFactory(SupportOpenHelperFactory(key))
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7,
                MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12)
            .build()
    }
    private val dao get() = database.ledger()
    internal val captures by lazy { PaymentCaptureRepository(database, this) }
    internal val dataGeneration get() = restoreCount.get()

    internal fun conversations() = kotlinx.coroutines.flow.flow {
        database.conversations().history().collect { emit(it) }
    }.flowOn(Dispatchers.IO)

    internal suspend fun conversation(id: String) = withContext(Dispatchers.IO) { database.conversations().load(id) }

    internal suspend fun saveTurn(turn: SavedTurn, generation: Long) = withContext(Dispatchers.IO) {
        database.withTransaction {
            // 与恢复操作串行，避免旧账本的回答写入新账本。
            if (generation == dataGeneration) database.conversations().append(turn)
        }
    }

    internal suspend fun deleteConversation(id: String) = withContext(Dispatchers.IO) {
        database.conversations().delete(id)
    }

    suspend fun observe() = withContext(Dispatchers.IO) {
        database.invalidationTracker.createFlow("entries", "tags", "accounts", "reports", "profile", "scenes", "scheduled_bills",
            "transfers")
            .conflate().map { snapshot() }.flowOn(Dispatchers.IO)
    }

    suspend fun snapshot(): LedgerSnapshot = withContext(Dispatchers.IO) {
        database.withTransaction {
            LedgerSnapshot(dao.entries(), dao.tags(), dao.accounts(), dao.reports(), dao.profile() ?: Profile(),
                dao.scenes(), dao.scheduledBills(), dao.transfers())
        }
    }

    internal suspend fun saveTag(
        kind: Kind,
        name: String,
        id: String? = null,
        style: LabelStyle? = null,
    ): Tag = withContext(Dispatchers.IO) {
        val trimmed = name.trim()
        if (!validName(trimmed)) throw LedgerError("标签名称需为 1–$MAX_NAME 个字。")
        database.withTransaction {
            val old = id?.let { dao.tag(it) ?: throw LedgerError("标签已变更，请重新打开。") }
            val duplicate = dao.tags().firstOrNull { it.kind == kind.name && it.name.lowercase(java.util.Locale.ROOT) == trimmed.lowercase(java.util.Locale.ROOT) }
            if (duplicate != null && duplicate.id != id) {
                throw LedgerError(if (duplicate.archived) "已有同名归档标签，可在标签管理中恢复。" else "已有同名标签。")
            }
            val saved = old?.copy(name = trimmed) ?: Tag(newId(), kind.name, trimmed)
            val styled = style?.let {
                saved.copy(iconKey = it.icon.name, iconColor = it.color.name)
            } ?: saved
            styled.also { dao.save(it) }
        }
    }

    suspend fun archiveTag(id: String, archive: Boolean) = withContext(Dispatchers.IO) {
        database.withTransaction {
            dao.tag(id)?.takeIf { it.archived != archive }?.let { dao.save(it.copy(archived = archive, sortOrder = null)) }
        }
    }

    suspend fun reorderTags(kind: Kind, order: List<String>) = database.withTransaction {
        val tags = dao.tags().filter { it.kind == kind.name && !it.archived }.associateBy { it.id }
        verifyOrder(order, tags.keys)
        dao.updateTags(order.mapIndexed { index, id -> tags.getValue(id).copy(sortOrder = index) })
    }

    suspend fun reorderScenes(order: List<String>) = database.withTransaction {
        val scenes = dao.scenes().associateBy { it.id }
        verifyOrder(order, scenes.keys)
        dao.updateScenes(order.mapIndexed { index, id -> scenes.getValue(id).copy(sortOrder = index) })
    }

    private fun verifyOrder(order: List<String>, ids: Set<String>) {
        if (order.size != ids.size || order.toSet() != ids) throw LedgerError("列表已更新，请重新排序。")
    }

    internal suspend fun saveScene(name: String, style: LabelStyle? = null): Scene = withContext(Dispatchers.IO) {
        val trimmed = name.trim()
        if (!validName(trimmed)) throw LedgerError("场景名称需为 1–$MAX_NAME 个字。")
        database.withTransaction {
            val key = trimmed.lowercase(Locale.ROOT)
            dao.scenes().firstOrNull { it.name.lowercase(Locale.ROOT) == key }
                ?: Scene(
                    newId(), trimmed,
                    iconKey = style?.icon?.name,
                    iconColor = style?.color?.name,
                ).also { dao.addScene(it) }
        }
    }

    suspend fun saveEntry(
        id: String?, kind: Kind, cents: Long, tagId: String, accountId: String?,
        note: String, occurredAt: Long, day: LocalDate, sceneId: String? = null, habitArea: String? = null,
        hasTime: Boolean = true,
    ) = withContext(Dispatchers.IO) {
        if (cents !in 1..MAX_CENTS) throw LedgerError("请输入有效金额，最多两位小数。")
        if (day !in FIRST_DAY..LAST_DAY) throw LedgerError("请重新选择流水日期。")
        if (occurredAt > System.currentTimeMillis()) throw LedgerError("流水时间不能晚于现在。")
        database.withTransaction {
            val old = id?.let { dao.entry(it) ?: throw LedgerError("流水已变更，请重新打开。") }
            if (old?.refundOfId != null) throw LedgerError("请在退款详情中编辑这笔流水。")
            if (old != null) {
                val refunded = dao.refundedCents(old.id)
                if (refunded > 0 && (kind != Kind.EXPENSE || cents < refunded)) {
                    throw LedgerError("原支出金额不能低于已退款金额。")
                }
                if (refunded > 0 && dao.earliestRefundDay(old.id)?.let { day.toString() > it } == true) {
                    throw LedgerError("原支出日期不能晚于关联的退款。")
                }
            }
            val tag = dao.tag(tagId)
            if (tag?.kind != kind.name || tag.archived && old?.tagId != tagId) throw LedgerError("请选择一个有效标签。")
            if (accountId != null) {
                val account = dao.account(accountId)
                if (account == null || account.archived && old?.accountId != accountId) throw LedgerError("请选择可用账户。")
            }
            if (sceneId != null && (kind != Kind.EXPENSE || dao.scene(sceneId) == null)) {
                throw LedgerError("请选择一个有效的支出场景。")
            }
            val area = if (old == null) habitArea else old.habitArea.takeIf { occurredAt == old.occurredAt }
            Entry(id ?: newId(), kind.name, cents, tagId, accountId, note.trim().take(MAX_NOTE),
                occurredAt, day.toString(), sceneId, area, hasTime).also { dao.save(it) }
        }
    }

    suspend fun deleteEntry(id: String) = withContext(Dispatchers.IO) {
        database.withTransaction {
            if (dao.refundedCents(id) > 0) throw LedgerError("这笔支出还有关联退款。请先核对退款记录，再决定是否删除。")
            dao.deleteEntry(id)
        }
    }

    internal suspend fun saveRefund(id: String?, originalId: String, cents: Long, accountId: String?,
        note: String, occurredAt: Long, day: LocalDate): Entry = withContext(Dispatchers.IO) {
        database.withTransaction {
            val old = id?.let { dao.entry(it)?.takeIf { row -> row.refundOfId != null }
                ?: throw LedgerError("退款已变更，请重新打开。") }
            val original = dao.entry(originalId)?.takeIf { it.isOriginalExpense }
                ?: throw LedgerError("请选择一笔有效的原支出。")
            if (day !in FIRST_DAY..LAST_DAY || day.toString() < original.day || occurredAt > System.currentTimeMillis()) {
                throw LedgerError("退款日期须在原支出当天或之后。")
            }
            if (cents !in 1..(original.cents - dao.refundedCents(original.id, id))) {
                throw LedgerError("退款金额不能超过原支出剩余可退金额。")
            }
            if (accountId != null) {
                val account = dao.account(accountId)
                if (account == null || account.archived && old?.accountId != accountId) throw LedgerError("请选择可用的到账账户。")
            }
            // 退款使用单独流水保存到账日期，统计通过关联关系扣减原消费。
            Entry(old?.id ?: newId(), Kind.EXPENSE.name, cents, original.tagId, accountId,
                note.trim().take(MAX_NOTE), occurredAt, day.toString(), original.sceneId, hasTime = false,
                refundOfId = original.id).also { dao.save(it) }
        }
    }

    internal suspend fun saveTransfer(
        id: String?, cents: Long, fromAccountId: String, toAccountId: String,
        note: String, occurredAt: Long, day: LocalDate, hasTime: Boolean,
    ) = withContext(Dispatchers.IO) {
        if (cents !in 1..MAX_CENTS) throw LedgerError("请输入有效的转账金额。")
        val utcDay = bookingDay(occurredAt, ZoneOffset.UTC)
        if (day !in FIRST_DAY..LAST_DAY) throw LedgerError("请重新选择转账日期。")
        if (occurredAt > System.currentTimeMillis()) throw LedgerError("转账时间不能晚于现在。")
        if (day !in utcDay.minusDays(1)..utcDay.plusDays(1)) {
            throw LedgerError("转账日期与记录时间不一致，请核对日期。")
        }
        if (fromAccountId == toAccountId) throw LedgerError("转出和转入账户不能相同。")
        database.withTransaction {
            val old = id?.let { dao.transfer(it) ?: throw LedgerError("转账已变更，请重新打开。") }
            val from = dao.account(fromAccountId)
            val to = dao.account(toAccountId)
            if (from == null || from.archived && old?.fromAccountId != fromAccountId ||
                to == null || to.archived && old?.toAccountId != toAccountId) {
                throw LedgerError("请选择可用的转出和转入账户。")
            }
            // 一条转账同时表达两端的余额变化，避免保存中断只写入一端。
            Transfer(old?.id ?: newId(), cents, fromAccountId, toAccountId,
                note.trim().take(MAX_NOTE), occurredAt, day.toString(), hasTime).also { dao.save(it) }
        }
    }

    internal suspend fun deleteTransfer(id: String) = withContext(Dispatchers.IO) { dao.deleteTransfer(id) }

    internal suspend fun saveScheduledBill(draft: ScheduledBill) = database.withTransaction {
        val old = draft.id.takeIf(String::isNotEmpty)?.let {
            dao.scheduledBill(it) ?: throw LedgerError("定时账单已变更，请重新打开。")
        }
        val start = LocalDate.parse(draft.startDay)
        val scheduleChanged = old == null || old.period != draft.period || old.startDay != draft.startDay
        if (start !in FIRST_DAY..LAST_DAY || scheduleChanged && start < LocalDate.now()) {
            throw LedgerError("请将首次日期设为今天或以后的日期。")
        }
        if (draft.cents !in 1..MAX_CENTS) throw LedgerError("请输入有效金额，最多两位小数。")
        val tag = dao.tag(draft.tagId)
        if (tag?.kind != draft.kind || tag.archived) throw LedgerError("请选择一个有效标签。")
        if (draft.accountId != null && dao.account(draft.accountId)?.archived != false) {
            throw LedgerError("请选择可用账户。")
        }
        if (draft.sceneId != null && (draft.kind != Kind.EXPENSE.name || dao.scene(draft.sceneId) == null)) {
            throw LedgerError("请选择一个有效的支出场景。")
        }
        val saved = draft.copy(id = old?.id ?: newId(), note = draft.note.trim().take(MAX_NOTE),
            lastRecordedDay = old?.lastRecordedDay)
        dao.save(saved)
        saved
    }

    // 以落库结果确认本期是否生成，避免把调度请求成功误报为已经入账。
    internal suspend fun recordedScheduledAmount(bill: ScheduledBill, day: LocalDate): Long? {
        return dao.entry(bill.entryId(day))?.cents
    }

    internal suspend fun deleteScheduledBill(id: String) = dao.deleteScheduledBill(id)

    internal suspend fun recordScheduledBills(
        zone: ZoneId = ZoneId.systemDefault(),
        today: LocalDate = LocalDate.now(zone),
        updateJob: Boolean = false,
    ): Boolean = database.withTransaction {
        val bills = dao.scheduledBills()
        val jobReady = !updateJob || ScheduledBillJob.update(app, bills.isNotEmpty())
        val due = bills.mapNotNull { bill -> bill.nextDay()?.takeIf { it <= today }?.let { bill to it } }
        if (due.isEmpty()) return@withTransaction jobReady
        val labels = LedgerSnapshot(tags = dao.tags(), accounts = dao.accounts())
        val now = System.currentTimeMillis()
        val currentDay = bookingDay(now, zone)
        for ((bill, firstDay) in due) {
            if (bill.unavailableReason(labels) != null) continue
            val days = generateSequence(firstDay) { bill.nextDay(it) }.takeWhile { it <= today }.take(366).toList()
            // 日期游标与流水同事务提交，系统任务重试或用户删掉流水时不会补出重复记录。
            dao.insertScheduledEntries(days.map { day ->
                // 当天生成的流水按当前时刻入账，补记使用原定日期的起点，保留余额校准的比较口径。
                val occurredAt = if (day == currentDay) now else day.atStartOfDay(zone).toInstant().toEpochMilli()
                Entry(bill.entryId(day), bill.kind, bill.cents, bill.tagId, bill.accountId, bill.note,
                    occurredAt, day.toString(), bill.sceneId, hasTime = false)
            })
            dao.save(bill.copy(lastRecordedDay = days.last().toString()))
        }
        jobReady
    }

    suspend fun clearHabitAreas() = withContext(Dispatchers.IO) { dao.clearHabitAreas() }

    internal suspend fun suggestLabelIcons(provider: Provider?): LabelIconPreview = withContext(Dispatchers.IO) {
        val targets = snapshot().styleLabels().filter { it.style == null }
        val key = provider?.let(secrets::modelKey)
        val modelStyles = if (provider != null && key != null && targets.isNotEmpty()) {
            try {
                LabelIcons.parse(modelClient.send(provider, key, LabelIcons.request(provider, targets.take(100))))
                    .filterKeys { it in 0 until minOf(100, targets.size) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emptyMap()
            }
        } else emptyMap()
        LabelIconPreview(targets.mapIndexed { index, target ->
            LabelIconChange(target, modelStyles[index] ?: LabelIcons.local(target.name, target.section))
        }, modelStyles.isNotEmpty())
    }

    internal suspend fun suggestLabelIcon(
        provider: Provider?,
        name: String,
        section: String,
    ): LabelIconSuggestion = withContext(Dispatchers.IO) {
        val target = StyleLabel("new-label", name.trim(), section, null)
        val key = provider?.let(secrets::modelKey)
        val modelStyle = if (provider != null && key != null) {
            try {
                LabelIcons.parse(modelClient.send(provider, key, LabelIcons.request(provider, listOf(target))))[0]
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        } else null
        LabelIconSuggestion(modelStyle ?: LabelIcons.local(target.name, section), modelStyle != null)
    }

    internal suspend fun saveLabelIcons(changes: List<LabelIconChange>, onlyUnstyled: Boolean = false) = database.withTransaction {
        val tags = dao.tags().associateBy(Tag::id)
        val scenes = dao.scenes().associateBy(Scene::id)
        val updatedTags = mutableListOf<Tag>()
        val updatedScenes = mutableListOf<Scene>()
        for ((target, style) in changes) {
            if (target.scene) {
                val old = scenes[target.id]?.takeIf { it.name == target.name && (!onlyUnstyled || it.iconKey == null) } ?: continue
                updatedScenes.add(old.copy(iconKey = style?.icon?.name, iconColor = style?.color?.name))
            } else {
                val old = tags[target.id]?.takeIf { it.name == target.name && (!onlyUnstyled || it.iconKey == null) } ?: continue
                updatedTags.add(old.copy(iconKey = style?.icon?.name, iconColor = style?.color?.name))
            }
        }
        if (updatedTags.isNotEmpty()) dao.updateTags(updatedTags)
        if (updatedScenes.isNotEmpty()) dao.updateScenes(updatedScenes)
    }

    suspend fun saveAccount(id: String?, type: AccountType, name: String, initial: Long?) = withContext(Dispatchers.IO) {
        val trimmed = name.trim()
        if (!validName(trimmed)) throw LedgerError("账户名称需为 1–$MAX_NAME 个字。")
        database.withTransaction {
            val old = id?.let { dao.account(it) ?: throw LedgerError("账户已变更，请重新打开。") }
            if (old == null && (initial == null || initial !in -MAX_CENTS..MAX_CENTS)) throw LedgerError("请输入有效的初始余额。")
            val saved = old?.copy(type = type.name, name = trimmed)
                ?: Account(newId(), type.name, trimmed, type.balanceFromInput(checkNotNull(initial)), System.currentTimeMillis())
            dao.save(saved)
            saved.id
        }
    }

    suspend fun calibrate(id: String, amount: Long) = withContext(Dispatchers.IO) {
        if (amount !in -MAX_CENTS..MAX_CENTS) throw LedgerError("请输入有效的余额。")
        database.withTransaction {
            val old = dao.account(id) ?: throw LedgerError("账户已变更，请重新打开。")
            dao.save(old.copy(baselineCents = AccountType.valueOf(old.type).balanceFromInput(amount),
                calibratedAt = System.currentTimeMillis()))
        }
    }

    suspend fun setDefaultAccount(id: String?) = database.withTransaction {
        if (id != null && dao.account(id)?.archived != false) throw LedgerError("请选择可用账户。")
        dao.setDefaultAccount(id)
    }

    suspend fun reorderAccounts(order: List<String>) = database.withTransaction {
        val accounts = dao.accounts().filterNot { it.archived }.associateBy { it.id }
        verifyOrder(order, accounts.keys)
        dao.updateAccounts(order.mapIndexed { index, id -> accounts.getValue(id).copy(sortOrder = index) })
    }

    suspend fun saveNickname(name: String) = withContext(Dispatchers.IO) {
        val trimmed = name.trim()
        if (trimmed.isNotEmpty() && !validName(trimmed)) throw LedgerError("昵称最多 $MAX_NAME 个字。")
        database.withTransaction { dao.save((dao.profile() ?: Profile()).copy(nickname = trimmed)) }
    }

    suspend fun saveAvatar(avatar: ByteArray?) = withContext(Dispatchers.IO) {
        database.withTransaction { dao.save((dao.profile() ?: Profile()).copy(avatar = avatar)) }
    }

    suspend fun replace(snapshot: LedgerSnapshot) = withContext(Dispatchers.IO) {
        database.withTransaction {
            database.conversations().clear()
            dao.clearEntries()
            database.paymentCaptures().clear()
            dao.clearTransfers()
            dao.clearScheduledBills()
            dao.clearTags()
            dao.clearScenes()
            dao.clearAccounts()
            dao.clearReports()
            dao.restoreTags(snapshot.tags)
            dao.restoreScenes(snapshot.scenes)
            dao.restoreAccounts(snapshot.accounts)
            dao.restoreEntries(snapshot.entries)
            dao.restoreTransfers(snapshot.transfers)
            dao.restoreScheduledBills(snapshot.scheduledBills)
            dao.restoreReports(snapshot.reports)
            dao.save(snapshot.profile)
            restoreCount.incrementAndGet()
        }
    }

    suspend fun testModel(provider: Provider, key: String) = withContext(Dispatchers.IO) {
        modelClient.testConnection(provider, key)
    }

    internal suspend fun recognizeBill(uri: Uri, provider: Provider): RecognizedBill = withContext(Dispatchers.IO) {
        val key = secrets.modelKey(provider) ?: throw LedgerError("请先在设置中保存 ${provider.title} 的 API Key。")
        val source = readBillSource(app, uri)
        val labels = BillLabels(snapshot())
        val request = BillImport.request(provider, source, LocalDate.now(), labels)
        val reply = modelClient.send(provider, key, request, readTimeout = 120_000)
        val current = snapshot()
        val parsed = BillImport.parse(reply, source.fingerprint, current.entries.filter { it.refundOfId == null }, BillLabels(current))
        val habits = LedgerHabits(current)
        parsed.copy(rows = parsed.rows.map(habits::classify))
    }

    internal suspend fun importBill(rows: List<BillRow>): Int = database.withTransaction {
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        if (rows.size !in 1..BILL_ROW_LIMIT || rows.distinctBy { it.id }.size != rows.size ||
            rows.any { !it.isReady(now, zone) }) throw LedgerError("请检查待导入流水的金额、日期、方向和类型。")
        val tags = dao.tags().associateBy { it.kind to it.name.lowercase(Locale.ROOT) }.toMutableMap()
        val scenes = dao.scenes().associateBy { it.name.lowercase(Locale.ROOT) }.toMutableMap()
        var count = 0
        for (row in rows) {
            // 同一次识别重新提交时保留已导入流水，包括用户之后对它做的编辑。
            if (dao.entry(row.id) != null) continue
            val kind = checkNotNull(row.kind)
            val name = row.type.trim()
            val tagKey = kind.name to name.lowercase(Locale.ROOT)
            val tag = tags.getOrPut(tagKey) { Tag(newId(), kind.name, name).also { dao.save(it) } }
            if (tag.archived) throw LedgerError("类型「${tag.name}」已归档，请在预览中改用其他类型。")
            val sceneName = row.scene.trim()
            val scene = if (kind == Kind.EXPENSE && sceneName.isNotEmpty()) {
                scenes.getOrPut(sceneName.lowercase(Locale.ROOT)) {
                    Scene(newId(), sceneName).also { dao.addScene(it) }
                }
            } else null
            dao.save(Entry(row.id, kind.name, checkNotNull(parseCents(row.amount.trim())), tag.id, null,
                row.note.trim(), checkNotNull(row.stamp(now, zone)), row.date.trim(), scene?.id,
                hasTime = row.time.isNotBlank()))
            count++
        }
        count
    }

    internal suspend fun suggestQuestions(provider: Provider, previous: List<String>): List<String> = withContext(Dispatchers.IO) {
        val key = secrets.modelKey(provider) ?: throw LedgerError("请先配置模型。")
        currentCoroutineContext().ensureActive()
        val reply = modelClient.send(provider, key, QuestionSuggestions.request(provider, previous), readTimeout = 30_000)
        currentCoroutineContext().ensureActive()
        QuestionSuggestions.parse(reply, previous)
    }

    internal suspend fun askQuestion(question: String, history: List<QuestionContext>, provider: Provider): LedgerAnswer =
        withContext(Dispatchers.IO) {
            if (!secrets.hasQuestionConsent(provider)) throw LedgerError("请先确认问答的数据发送范围。")
            val key = secrets.modelKey(provider) ?: throw LedgerError("请先在设置中保存 ${provider.title} 的 API Key。")
            val restoreVersion = restoreCount.get()
            val requestContext = currentCoroutineContext()
            val result = LedgerQuestions.answer(snapshot(), question, history, LocalDate.now(), provider) { request ->
                // 清空对话后，已发出的网络请求可能仍在返回，但不能继续发送下一阶段的旧问题数据。
                requestContext.ensureActive()
                if (restoreVersion != restoreCount.get()) throw LedgerError("账本已恢复，请重新提问。")
                modelClient.send(provider, key, request, readTimeout = 45_000)
            }
            if (restoreVersion != restoreCount.get()) throw LedgerError("账本已恢复，请重新提问。")
            result
        }

    private fun newId() = UUID.randomUUID().toString()

    companion object {
        const val DATABASE_NAME = "wmm-ledger.db"
        private var sharedInstance: LedgerRepository? = null

        // 前台和系统后台任务共用连接，Room 可以及时把后台生成的流水通知到界面。
        @Synchronized
        internal fun shared(context: Context): LedgerRepository =
            sharedInstance ?: LedgerRepository(context).also { sharedInstance = it }

        fun bookingDay(occurredAt: Long, zone: ZoneId = ZoneId.systemDefault()): LocalDate =
            Instant.ofEpochMilli(occurredAt).atZone(zone).toLocalDate()
    }
}
