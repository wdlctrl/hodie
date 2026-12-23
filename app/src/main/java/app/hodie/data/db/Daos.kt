package app.hodie.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface PairedBrowserDao {
    @Insert
    suspend fun insert(browser: PairedBrowser): Long

    @Query("SELECT * FROM paired_browsers WHERE token_hash = :hash AND revoked_at IS NULL LIMIT 1")
    suspend fun findActive(hash: String): PairedBrowser?

    @Query("UPDATE paired_browsers SET last_seen_at = :now WHERE id = :id")
    suspend fun touch(id: Long, now: Long)

    @Query("UPDATE paired_browsers SET revoked_at = :now WHERE id = :id")
    suspend fun revoke(id: Long, now: Long)

    @Query("SELECT * FROM paired_browsers WHERE revoked_at IS NULL ORDER BY last_seen_at DESC")
    fun observeActive(): Flow<List<PairedBrowser>>
}

@Dao
interface SettingDao {
    @Upsert
    suspend fun put(setting: Setting)

    @Query("SELECT value FROM settings WHERE `key` = :key")
    suspend fun get(key: String): String?

    @Query("DELETE FROM settings WHERE `key` = :key")
    suspend fun delete(key: String)
}

// ---------- Tasks ----------

/** Linha de task_tags já com os dados da tag, para montar as listas numa consulta só. */
data class TaskTagRow(
    @androidx.room.ColumnInfo(name = "task_id") val taskId: Long,
    val id: Long,
    val name: String,
    val color: String?,
)

@Dao
interface TaskDao {
    @Insert suspend fun insert(task: Task): Long
    @androidx.room.Update suspend fun update(task: Task)

    @Query("DELETE FROM tasks WHERE id = :id")
    suspend fun delete(id: Long): Int

    @Query("SELECT * FROM tasks WHERE id = :id")
    suspend fun get(id: Long): Task?

    @Query("SELECT * FROM tasks WHERE parent_id = :parentId ORDER BY position, id")
    suspend fun children(parentId: Long): List<Task>

    @Query("SELECT * FROM tasks WHERE source = :source AND source_id = :sourceId")
    suspend fun findBySource(source: String, sourceId: String): Task?

    /** Tudo: o volume de uma pessoa (centenas a poucos milhares) cabe em memória. */
    @Query("SELECT * FROM tasks")
    suspend fun all(): List<Task>

    @Query("SELECT * FROM tasks")
    fun observeAll(): Flow<List<Task>>

    @Query("SELECT task_tags.task_id, tags.id, tags.name, tags.color FROM task_tags JOIN tags ON tags.id = task_tags.tag_id")
    suspend fun tagRows(): List<TaskTagRow>

    @Query("SELECT task_tags.task_id, tags.id, tags.name, tags.color FROM task_tags JOIN tags ON tags.id = task_tags.tag_id")
    fun observeTagRows(): Flow<List<TaskTagRow>>

    @Query("SELECT * FROM tasks WHERE remind = 1 AND completed_at IS NULL AND due_date IS NOT NULL")
    suspend fun withReminder(): List<Task>

    @Query("UPDATE tasks SET position = :position WHERE id = :id")
    suspend fun setPosition(id: Long, position: Int)

    @Query("DELETE FROM tasks WHERE parent_id = :parentId AND kind = :kind")
    suspend fun deleteChildren(parentId: Long, kind: String)

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM tasks WHERE parent_id IS :parentId")
    suspend fun nextPosition(parentId: Long?): Int

    @Query("SELECT DISTINCT url FROM tasks WHERE url IS NOT NULL")
    suspend fun urls(): List<String>

    @Query("DELETE FROM task_tags WHERE task_id = :taskId")
    suspend fun clearTags(taskId: Long)

    @Insert(onConflict = androidx.room.OnConflictStrategy.IGNORE)
    suspend fun addTag(row: TaskTag)
}

@Dao
interface AttachmentDao {
    @Insert suspend fun insert(row: TaskAttachment): Long

    @Query("SELECT * FROM task_attachments ORDER BY id")
    suspend fun all(): List<TaskAttachment>

    @Query("SELECT * FROM task_attachments ORDER BY id")
    fun observeAll(): Flow<List<TaskAttachment>>

    @Query("SELECT * FROM task_attachments WHERE id = :id")
    suspend fun get(id: Long): TaskAttachment?

    @Query("DELETE FROM task_attachments WHERE id = :id")
    suspend fun delete(id: Long): Int
}

@Dao
interface TagDao {
    @Query("SELECT * FROM tags ORDER BY name COLLATE NOCASE")
    suspend fun all(): List<Tag>

    @Query("SELECT * FROM tags WHERE name = :name COLLATE NOCASE LIMIT 1")
    suspend fun find(name: String): Tag?

    @Insert suspend fun insert(tag: Tag): Long

    @Query("UPDATE tags SET color = :color WHERE id = :id AND color IS NULL")
    suspend fun fillColor(id: Long, color: String)
}

// ---------- Inbox ----------

@Dao
interface CaptureDao {
    @Insert suspend fun insert(capture: Capture): Long

    @Query("SELECT * FROM captures WHERE id = :id")
    suspend fun get(id: Long): Capture?

    @Query("UPDATE captures SET module = :module, target_id = :targetId WHERE id = :id")
    suspend fun retarget(id: Long, module: String, targetId: Long)

    @Insert suspend fun insertBook(book: Book): Long
    @Query("DELETE FROM books WHERE id = :id") suspend fun deleteBook(id: Long)

    @Insert suspend fun insertHabit(habit: Habit): Long
    @Query("DELETE FROM habits WHERE id = :id") suspend fun deleteHabit(id: Long)
    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM habits") suspend fun nextHabitPosition(): Int

    @Insert suspend fun insertLink(link: Link): Long
    @Query("SELECT id FROM links WHERE url = :url") suspend fun findLink(url: String): Long?
    /** Só apaga se o link nasceu desta captura (um link já salvo antes fica). */
    @Query("DELETE FROM links WHERE id = :id AND created_at >= :since") suspend fun deleteLink(id: Long, since: Long)
}

@Dao
interface HabitDao {
    @Insert suspend fun insert(habit: Habit): Long
    @androidx.room.Update suspend fun update(habit: Habit)
    @Query("DELETE FROM habits WHERE id = :id") suspend fun delete(id: Long): Int
    @Query("SELECT * FROM habits WHERE id = :id") suspend fun get(id: Long): Habit?
    @Query("SELECT * FROM habits ORDER BY position, id") suspend fun all(): List<Habit>
    @Query("SELECT * FROM habits ORDER BY position, id") fun observeAll(): Flow<List<Habit>>
    @Query("SELECT * FROM habits WHERE source = :source AND source_id = :sourceId")
    suspend fun findBySource(source: String, sourceId: String): Habit?
    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM habits") suspend fun nextPosition(): Int

    @Query("SELECT * FROM habit_checks") suspend fun allChecks(): List<HabitCheck>
    @Query("SELECT * FROM habit_checks") fun observeChecks(): Flow<List<HabitCheck>>
    @Query("SELECT * FROM habit_checks WHERE habit_id = :habitId") suspend fun checks(habitId: Long): List<HabitCheck>
    @Query("SELECT * FROM habit_checks WHERE habit_id = :habitId AND date = :date")
    suspend fun check(habitId: Long, date: String): HabitCheck?
    @Insert(onConflict = androidx.room.OnConflictStrategy.REPLACE) suspend fun putCheck(check: HabitCheck)
    @Insert(onConflict = androidx.room.OnConflictStrategy.REPLACE) suspend fun putChecks(checks: List<HabitCheck>)
    @Query("DELETE FROM habit_checks WHERE habit_id = :habitId AND date = :date")
    suspend fun deleteCheck(habitId: Long, date: String): Int
}

data class BookTagRow(
    @androidx.room.ColumnInfo(name = "book_id") val bookId: Long,
    val id: Long,
    val name: String,
    val color: String?,
)

@Dao
interface BookDao {
    @Insert suspend fun insert(book: Book): Long
    @androidx.room.Update suspend fun update(book: Book)
    @Query("DELETE FROM books WHERE id = :id") suspend fun delete(id: Long): Int
    @Query("SELECT * FROM books WHERE id = :id") suspend fun get(id: Long): Book?
    @Query("SELECT * FROM books") suspend fun all(): List<Book>
    @Query("SELECT * FROM books") fun observeAll(): Flow<List<Book>>
    @Query("SELECT * FROM books WHERE source = :source AND source_id = :sourceId")
    suspend fun findBySource(source: String, sourceId: String): Book?

    @Query("SELECT bt.book_id, t.id, t.name, t.color FROM book_tags bt JOIN tags t ON t.id = bt.tag_id ORDER BY t.name COLLATE NOCASE")
    suspend fun tagRows(): List<BookTagRow>
    @Query("SELECT bt.book_id, t.id, t.name, t.color FROM book_tags bt JOIN tags t ON t.id = bt.tag_id ORDER BY t.name COLLATE NOCASE")
    fun observeTagRows(): Flow<List<BookTagRow>>
    @Query("DELETE FROM book_tags WHERE book_id = :bookId") suspend fun clearTags(bookId: Long)
    @Insert(onConflict = androidx.room.OnConflictStrategy.IGNORE) suspend fun addTag(tag: BookTag)
}

data class LinkTagRow(
    @androidx.room.ColumnInfo(name = "link_id") val linkId: Long,
    val id: Long,
    val name: String,
    val color: String?,
)

/** De onde veio cada link salvo pela Inbox (app, painel ou "Compartilhar"). */
data class LinkOriginRow(
    @androidx.room.ColumnInfo(name = "target_id") val linkId: Long,
    val origin: String,
)

@Dao
interface LinkDao {
    @Insert suspend fun insert(link: Link): Long
    @androidx.room.Update suspend fun update(link: Link)
    @Query("DELETE FROM links WHERE id = :id") suspend fun delete(id: Long): Int
    @Query("SELECT * FROM links WHERE id = :id") suspend fun get(id: Long): Link?
    @Query("SELECT * FROM links WHERE url = :url") suspend fun findByUrl(url: String): Link?
    @Query("SELECT * FROM links WHERE source = :source AND source_id = :sourceId") suspend fun findBySource(source: String, sourceId: String): Link?
    @Query("SELECT * FROM links") suspend fun all(): List<Link>
    @Query("SELECT * FROM links") fun observeAll(): Flow<List<Link>>

    @Query("SELECT lt.link_id, t.id, t.name, t.color FROM link_tags lt JOIN tags t ON t.id = lt.tag_id ORDER BY t.name COLLATE NOCASE")
    suspend fun tagRows(): List<LinkTagRow>
    @Query("SELECT lt.link_id, t.id, t.name, t.color FROM link_tags lt JOIN tags t ON t.id = lt.tag_id ORDER BY t.name COLLATE NOCASE")
    fun observeTagRows(): Flow<List<LinkTagRow>>
    @Query("DELETE FROM link_tags WHERE link_id = :linkId") suspend fun clearTags(linkId: Long)
    @Insert(onConflict = androidx.room.OnConflictStrategy.IGNORE) suspend fun addTag(tag: LinkTag)

    @Query("SELECT target_id, origin FROM captures WHERE module = 'link' ORDER BY created_at")
    suspend fun origins(): List<LinkOriginRow>
    @Query("SELECT target_id, origin FROM captures WHERE module = 'link' ORDER BY created_at")
    fun observeOrigins(): Flow<List<LinkOriginRow>>

    /** Links ainda sem título que valem uma busca na página. */
    @Query("SELECT * FROM links WHERE title IS NULL AND url LIKE 'http%' ORDER BY created_at DESC LIMIT :limit")
    suspend fun untitled(limit: Int): List<Link>
    @Query("SELECT DISTINCT domain FROM links") suspend fun domains(): List<String>
    @Query("UPDATE links SET title = :title WHERE id = :id AND title IS NULL") suspend fun fillTitle(id: Long, title: String)
}

// ---------- Blocos ----------

@Dao
interface BlockDao {
    @Query("SELECT * FROM block_rules") suspend fun rules(): List<BlockRule>
    @Query("SELECT * FROM block_rules WHERE `key` = :key") suspend fun rule(key: String): BlockRule?
    @Upsert suspend fun putRule(rule: BlockRule)

    @Query("SELECT * FROM block_goals WHERE archived_at IS NULL ORDER BY position, id") suspend fun goals(): List<BlockGoal>
    @Query("SELECT * FROM block_goals WHERE id = :id") suspend fun goal(id: Long): BlockGoal?
    @Insert suspend fun insertGoal(goal: BlockGoal): Long
    @androidx.room.Update suspend fun updateGoal(goal: BlockGoal)

    @Query("SELECT * FROM goal_progress WHERE date = :date") suspend fun progress(date: String): List<GoalProgress>
    @Query("SELECT * FROM goal_progress WHERE goal_id = :goalId AND date = :date AND start = :start")
    suspend fun progress(goalId: Long, date: String, start: String): GoalProgress?
    @Upsert suspend fun putProgress(p: GoalProgress)

    @Query("SELECT * FROM day_plans WHERE date = :date") suspend fun plan(date: String): DayPlan?
    @Upsert suspend fun putPlan(plan: DayPlan)
    @Query("SELECT * FROM plan_tasks WHERE date = :date ORDER BY position, task_id") suspend fun planTasks(date: String): List<PlanTask>
    /** Postas em bloco antes de [date] (para o "de ontem"). */
    @Query("SELECT * FROM plan_tasks WHERE date < :date AND date >= :since ORDER BY date DESC") suspend fun planTasksBefore(date: String, since: String): List<PlanTask>
    @Upsert suspend fun putPlanTask(p: PlanTask)
    @Query("DELETE FROM plan_tasks WHERE task_id = :taskId AND date <= :date") suspend fun clearPlanTask(taskId: Long, date: String)
    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM plan_tasks WHERE date = :date AND start = :start") suspend fun nextPlanPosition(date: String, start: String): Int
}

// ---------- Material do projeto ----------

@Dao
interface MaterialDao {
    @Query("SELECT * FROM project_links WHERE project_id = :projectId ORDER BY created_at, link_id")
    suspend fun links(projectId: Long): List<ProjectLink>
    @Query("SELECT * FROM project_books WHERE project_id = :projectId ORDER BY created_at, book_id")
    suspend fun books(projectId: Long): List<ProjectBook>

    @Insert(onConflict = androidx.room.OnConflictStrategy.IGNORE) suspend fun addLink(row: ProjectLink)
    @Insert(onConflict = androidx.room.OnConflictStrategy.IGNORE) suspend fun addBook(row: ProjectBook)
    @Query("DELETE FROM project_links WHERE project_id = :projectId AND link_id = :linkId")
    suspend fun removeLink(projectId: Long, linkId: Long): Int
    @Query("DELETE FROM project_books WHERE project_id = :projectId AND book_id = :bookId")
    suspend fun removeBook(projectId: Long, bookId: Long): Int

    @Query("SELECT * FROM project_links WHERE project_id = :projectId ORDER BY created_at, link_id")
    fun observeLinks(projectId: Long): Flow<List<ProjectLink>>
    @Query("SELECT * FROM project_books WHERE project_id = :projectId ORDER BY created_at, book_id")
    fun observeBooks(projectId: Long): Flow<List<ProjectBook>>
}
