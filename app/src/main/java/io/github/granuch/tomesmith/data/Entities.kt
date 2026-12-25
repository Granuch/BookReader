package io.github.granuch.tomesmith.data

import androidx.room3.ColumnInfo
import androidx.room3.Embedded
import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.Index
import androidx.room3.PrimaryKey
import io.github.granuch.tomesmith.book.BookError
import io.github.granuch.tomesmith.book.BookFormat
import io.github.granuch.tomesmith.book.ReadingDirection
import io.github.granuch.tomesmith.settings.BookText
import io.github.granuch.tomesmith.book.TextEncoding

/** The colors that a quote can have. All quotes were blue before there was a choice. */
enum class QuoteColor { BLUE, YELLOW, GREEN, RED }

enum class BookStatus { PLANNED, READING, FINISHED, DROPPED }

/**
 * A book is identified by the hash of its file, so it keeps its history when the file is moved
 * or renamed. Rows are never deleted: a book without files is hidden, but its statistics stay.
 */
@Entity(tableName = "book", indices = [Index("contentHash", unique = true), Index("seriesId")])
data class BookEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val contentHash: String,
    val format: BookFormat,
    val title: String,
    val language: String?,
    val annotation: String?,
    val seriesId: Long?,
    val seriesNumber: Double?,
    val coverFile: String?,
    val status: BookStatus = BookStatus.PLANNED,
    val addedAt: Long,
    /** Version of the code that extracted the metadata; an older one means the file has to be read again. */
    val metadataVersion: Int,
    /** The number that all versions of the same book share; see `versions`. */
    val identifier: String? = null,
)

/** A file in the book folder. [error] is set instead of [bookId] when the file cannot be read. */
@Entity(
    tableName = "book_file",
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["bookId"])],
    indices = [Index("bookId")],
)
data class BookFileEntity(
    @PrimaryKey val documentId: String,
    val bookId: Long?,
    val name: String,
    val path: String,
    val size: Long,
    val modifiedAt: Long,
    val error: BookError?,
)

@Entity(tableName = "author", indices = [Index("name", unique = true)])
data class AuthorEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val sortName: String)

@Entity(
    tableName = "book_author",
    primaryKeys = ["bookId", "authorId"],
    foreignKeys = [
        ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["bookId"]),
        ForeignKey(entity = AuthorEntity::class, parentColumns = ["id"], childColumns = ["authorId"]),
    ],
    indices = [Index("authorId")],
)
data class BookAuthorEntity(val bookId: Long, val authorId: Long, val position: Int)

@Entity(tableName = "series", indices = [Index("name", unique = true)])
data class SeriesEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String)

@Entity(tableName = "book_genre", primaryKeys = ["bookId", "genre"])
data class BookGenreEntity(val bookId: Long, val genre: String)

/** The encoding of a plain text, chosen by the user because it was not recognized. */
@Entity(
    tableName = "book_encoding",
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["bookId"])],
)
data class BookEncodingEntity(@PrimaryKey val bookId: Long, val encoding: TextEncoding)

/** To which side the pages of a book turn, chosen by the user. Without a row the file decides. */
@Entity(
    tableName = "book_direction",
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["bookId"])],
)
data class BookDirectionEntity(@PrimaryKey val bookId: Long, val direction: ReadingDirection)

/** The look that the user has chosen for this book only. A row without any value means that nothing was changed yet. */
@Entity(
    tableName = "book_text",
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["bookId"])],
)
data class BookTextEntity(@PrimaryKey val bookId: Long, @Embedded val text: BookText)

/** An older version of a book that the user wants to keep. */
@Entity(
    tableName = "version_kept",
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["bookId"])],
)
data class VersionKeptEntity(@PrimaryKey val bookId: Long)

/** A book without a title or an author that the user wants to leave like that. */
@Entity(
    tableName = "left_as_is",
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["bookId"])],
)
data class LeftAsIsEntity(@PrimaryKey val bookId: Long)

/** What `namesIn` has found in a book, one name with its number in every line. Reading a whole book again takes a moment. */
@Entity(
    tableName = "book_names",
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["bookId"])],
)
data class BookNamesEntity(@PrimaryKey val bookId: Long, val names: String)

/** A shelf made by the user. */
@Entity(tableName = "shelf", indices = [Index("name", unique = true)])
data class ShelfEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String)

/** A book may stand on several shelves. */
@Entity(
    tableName = "shelf_book",
    primaryKeys = ["shelfId", "bookId"],
    foreignKeys = [
        ForeignKey(entity = ShelfEntity::class, parentColumns = ["id"], childColumns = ["shelfId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["bookId"]),
    ],
    indices = [Index("bookId")],
)
data class ShelfBookEntity(val shelfId: Long, val bookId: Long)

/**
 * What the user has corrected by hand. It is kept apart from what the file says, so a new scan cannot
 * erase it and every field can go back. Null means "as in the file", and an empty text "none".
 */
@Entity(
    tableName = "book_correction",
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["bookId"])],
)
data class BookCorrectionEntity(
    @PrimaryKey val bookId: Long,
    val title: String? = null,
    /** One name in every line. */
    val authors: String? = null,
    /** The first of [authors] in the form for alphabetical lists. */
    val authorSort: String? = null,
    val series: String? = null,
    /** Belongs to [series]: without a corrected series it means nothing. */
    val seriesNumber: Double? = null,
    val annotation: String? = null,
)

/** [charOffset] is counted in characters of the text. */
@Entity(
    tableName = "reading_position",
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["bookId"])],
)
data class ReadingPositionEntity(
    @PrimaryKey val bookId: Long,
    val charOffset: Int,
    val bookLength: Int,
    val updatedAt: Long,
)

/** Times are UTC milliseconds; [zone] is the time zone where the reading happened. */
@Entity(
    tableName = "reading_session",
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["bookId"])],
    indices = [Index("bookId"), Index("startedAt")],
)
data class ReadingSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookId: Long,
    val startedAt: Long,
    val zone: String,
)

/**
 * A day on which a book was read to the end. A book that was read again has several, and one that was finished
 * in another reader has none until the user adds it. [zone] is the time zone where it happened.
 */
@Entity(
    tableName = "book_finish",
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["bookId"])],
    indices = [Index("bookId")],
)
data class BookFinishEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookId: Long,
    val finishedAt: Long,
    val zone: String,
)

/** One page that was shown. All statistics are derived from these rows. */
@Entity(
    tableName = "page_visit",
    foreignKeys = [ForeignKey(entity = ReadingSessionEntity::class, parentColumns = ["id"], childColumns = ["sessionId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("sessionId"), Index("openedAt")],
)
data class PageVisitEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val openedAt: Long,
    /** How long the page was really on the screen. */
    val shownMs: Long,
    /** The part of [shownMs] that counts as reading. */
    val countedMs: Long,
    val startOffset: Int,
    val endOffset: Int,
)

/**
 * A page the user wants to find again. [charOffset] is the first character of that page, and [excerpt] the
 * text that follows, so that the bookmark can be recognized without the book. A PDF and a comic have no excerpt.
 */
@Entity(
    tableName = "bookmark",
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["bookId"])],
    indices = [Index("bookId", "charOffset", unique = true)],
)
data class BookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookId: Long,
    val charOffset: Int,
    val excerpt: String,
    val createdAt: Long,
)

/**
 * A piece of the text that the user wants to keep, with an optional [note]. The words are stored as well, so
 * a quote stays readable without its book. When a newer version of the book does not contain the words any
 * more, [startOffset] and [endOffset] are the same: the quote has a place, but nothing to mark.
 *
 * In a PDF the offsets are a page and the one after it, as everywhere, and [startLetter] and [endLetter] say
 * where on that page the words are. They are only a hint: the words decide, because another version of
 * Android may count the letters of a page differently. In all other books both are null.
 */
@Entity(
    tableName = "quote",
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["bookId"])],
    indices = [Index("bookId", "startOffset")],
)
data class QuoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookId: Long,
    val startOffset: Int,
    val endOffset: Int,
    val text: String,
    val note: String?,
    val createdAt: Long,
    val startLetter: Int? = null,
    val endLetter: Int? = null,
    @ColumnInfo(defaultValue = "BLUE") val color: QuoteColor = QuoteColor.BLUE,
)

/** A book with a star. */
@Entity(
    tableName = "favorite",
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["bookId"])],
)
data class FavoriteEntity(@PrimaryKey val bookId: Long)

/**
 * A cover that the user has chosen. The [picture] itself is stored, because it is in no book: without it a
 * backup would lose it. [name] is the file from which the library shows it.
 */
@Entity(
    tableName = "own_cover",
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["bookId"])],
)
class OwnCoverEntity(@PrimaryKey val bookId: Long, val name: String, val picture: ByteArray)
