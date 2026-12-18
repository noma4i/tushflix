package pub.kinopub.venomoose.ui

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.appcompat.app.AlertDialog
import coil.load
import kotlinx.coroutines.launch
import pub.kinopub.venomoose.R
import pub.kinopub.venomoose.VenomooseApp
import pub.kinopub.venomoose.databinding.ActivityInfoBinding
import pub.kinopub.venomoose.model.Item

/**
 * Item details screen. Old app: InfoActivity (singleTop, parent RootActivity).
 * Loads one item from api/v1/items/{id} and shows metadata. Play opens
 * PlayerActivity. Bookmark add needs a folder picker: later step (STATUS.md).
 */
class InfoActivity : FragmentActivity() {

    private lateinit var binding: ActivityInfoBinding
    private var currentItem: Item? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityInfoBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Content entrance: fade + rise once per open.
        binding.infoContent.alpha = 0f
        binding.infoContent.translationY = 48f
        binding.infoContent.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(260)
            .setInterpolator(android.view.animation.DecelerateInterpolator())
            .start()

        binding.btnPlay.setOnClickListener {
            val id = currentItem?.id ?: 0
            if (id > 0) {
                startActivity(Intent(this, PlayerActivity::class.java).apply {
                    putExtra("item_id", id)
                })
            }
        }

        binding.btnBookmark.setOnClickListener {
            showFolderPicker()
        }
        binding.btnSeasons.setOnClickListener {
            startActivity(Intent(this, SeasonActivity::class.java).apply {
                putExtra("item_id", currentItem?.id ?: 0)
            })
        }
        binding.btnEpisodes.setOnClickListener {
            startActivity(Intent(this, VideoActivity::class.java).apply {
                putExtra("item_id", currentItem?.id ?: 0)
            })
        }
        binding.btnComments.setOnClickListener {
            startActivity(Intent(this, CommentsActivity::class.java).apply {
                putExtra("item_id", currentItem?.id ?: 0)
            })
        }

        val itemId = intent.getIntExtra("item_id", 0)
        if (itemId > 0) loadItem(itemId)
    }

    private fun loadItem(itemId: Int) {
        val app = application as VenomooseApp
        lifecycleScope.launch {
            try {
                val item = app.apiClient.catalog.getItemDetails(itemId).item
                if (item == null) {
                    Toast.makeText(this@InfoActivity, R.string.error_server, Toast.LENGTH_LONG).show()
                    return@launch
                }
                currentItem = item
                bind(item)
            } catch (_: Exception) {
                Toast.makeText(this@InfoActivity, R.string.error_server, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun showFolderPicker() {
        val itemId = currentItem?.id ?: 0
        if (itemId <= 0) {
            Toast.makeText(this, R.string.error_server, Toast.LENGTH_SHORT).show()
            return
        }
        val app = application as VenomooseApp
        lifecycleScope.launch {
            val folders = try {
                app.apiClient.catalog.getBookmarks().items ?: emptyList()
            } catch (_: Exception) {
                emptyList()
            }
            if (folders.isEmpty()) {
                Toast.makeText(this@InfoActivity, R.string.bookmarks_empty, Toast.LENGTH_SHORT).show()
                return@launch
            }
            AlertDialog.Builder(this@InfoActivity)
                .setTitle(R.string.bookmark_pick_folder)
                .setItems(folders.map { it.title ?: "" }.toTypedArray()) { _, which ->
                    addBookmark(itemId, folders[which].id ?: 0)
                }
                .show()
        }
    }

    private fun addBookmark(itemId: Int, folderId: Int) {
        val app = application as VenomooseApp
        lifecycleScope.launch {
            try {
                app.apiClient.catalog.addBookmarkItem(itemId, folderId)
                Toast.makeText(this@InfoActivity, R.string.bookmark_added, Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                android.util.Log.e("VenomooseBookmark", "add failed item=$itemId folder=$folderId", e)
                Toast.makeText(this@InfoActivity, R.string.error_server, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun bind(item: Item) {
        binding.infoTitle.text = item.title ?: ""
        binding.infoYear.text = item.year?.toString() ?: ""
        binding.infoRating.text = buildString {
            item.kinopoiskRating?.let { append("KP ").append(it) }
            item.imdbRating?.let {
                if (isNotEmpty()) append(" / ")
                append("IMDB ").append(it)
            }
        }
        binding.infoGenres.text = item.genres?.joinToString(", ") { it.title ?: "" } ?: ""
        binding.infoPlot.text = item.plot ?: ""
        binding.infoCast.text = item.cast ?: ""
        binding.infoDirector.text = item.director ?: ""
        val posterUrl = item.posters?.big?.takeIf { it.isNotBlank() }
            ?: item.posters?.medium.orEmpty()
        binding.btnSeasons.visibility =
            if (!item.seasons.isNullOrEmpty()) android.view.View.VISIBLE else android.view.View.GONE
        binding.btnEpisodes.visibility =
            if ((item.videos?.size ?: 0) > 1) android.view.View.VISIBLE else android.view.View.GONE
        val backdropUrl = item.posters?.wide?.takeIf { it.isNotBlank() } ?: posterUrl
        if (backdropUrl.isNotBlank()) {
            binding.infoBackdrop.load(backdropUrl) { crossfade(400) }
        }
        if (posterUrl.isNotBlank()) {
            binding.infoPoster.load(posterUrl) { crossfade(300) }
        }
    }
}