package ir.subrunner.data

import androidx.paging.PagingSource
import androidx.paging.PagingState
import ir.subrunner.database.PassedRow

/** Keyset (never OFFSET) pagination over the PASSED set, ordered by best latency. */
class PassedPagingSource(
    private val repository: NodeRepository,
    private val includeInsecure: Boolean,
    private val protocol: String = "",
    private val search: String = "",
    private val networkClass: String = "",
    private val confirmedOnly: Boolean = false,
) : PagingSource<PassedPagingSource.Key, PassedRow>() {

    data class Key(val latency: Long, val id: Long)

    override fun getRefreshKey(state: PagingState<Key, PassedRow>): Key? {
        val anchor = state.anchorPosition ?: return null
        val page = state.closestPageToPosition(anchor) ?: return null
        val row = page.data.firstOrNull() ?: return null
        return Key(row.bestLatencyMs ?: 0L, row.id)
    }

    override suspend fun load(params: LoadParams<Key>): LoadResult<Key, PassedRow> = try {
        val key = params.key ?: Key(-1L, 0L)
        val rows = repository.passedPage(
            includeInsecure = includeInsecure,
            protocol = protocol,
            search = search,
            networkClass = networkClass,
            confirmedOnly = confirmedOnly,
            afterLatency = key.latency,
            afterId = key.id,
            limit = params.loadSize.coerceIn(1, 200),
        )
        val last = rows.lastOrNull()
        LoadResult.Page(
            data = rows,
            prevKey = null,
            nextKey = last?.let { Key(it.bestLatencyMs ?: 0L, it.id) }
                ?.takeIf { rows.size >= params.loadSize },
        )
    } catch (e: Exception) {
        LoadResult.Error(e)
    }
}
