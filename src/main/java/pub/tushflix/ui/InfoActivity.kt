package pub.tushflix.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.appcompat.app.AlertDialog
import coil.load
import kotlinx.coroutines.launch
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.databinding.ActivityInfoBinding
import pub.tushflix.model.Item

/**
 * Item details screen (singleTop). Loads one item from api/v1/items/{id}
 * and shows metadata. Play opens PlayerActivity; the bookmark button opens
 * a folder picker dialog and adds the item to the chosen folder.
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
        val app = application as TushflixApp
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
        val app = application as TushflixApp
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
        val app = application as TushflixApp
        lifecycleScope.launch {
            try {
                app.apiClient.catalog.addBookmarkItem(itemId, folderId)
                Toast.makeText(this@InfoActivity, R.string.bookmark_added, Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                android.util.Log.e("TushflixBookmark", "add failed item=$itemId folder=$folderId", e)
                Toast.makeText(this@InfoActivity, R.string.error_server, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun bind(item: Item) {
        val (local, original) = splitTitle(item.title)
        binding.infoTitle.text = local
        binding.infoOriginal.text = original.orEmpty()
        binding.infoOriginal.visibility = if (original != null) View.VISIBLE else View.GONE
        bindChip(binding.chipYear, binding.infoYear, item.year?.takeIf { it != 0 }?.toString())
        bindChip(
            binding.chipKp, binding.infoKp,
            item.kinopoiskRating?.takeIf { it != 0.0 }?.let { "KP $it" }
        )
        bindChip(
            binding.chipImdb, binding.infoImdb,
            item.imdbRating?.takeIf { it != 0.0 }?.let { "IMDB $it" }
        )
        bindChip(binding.chipQuality, binding.infoQuality, item.quality)
        binding.infoGenres.text = item.genres?.joinToString(", ") { it.title ?: "" } ?: ""
        binding.infoPlot.text = item.plot ?: ""
        bindLabeled(binding.infoCast, R.string.info_cast_label, item.cast)
        bindLabeled(binding.infoDirector, R.string.info_director_label, item.director)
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
        binding.btnPlay.requestFocus()
    }

    private fun bindChip(chip: View, label: TextView, value: String?) {
        if (value.isNullOrBlank()) {
            chip.visibility = View.GONE
        } else {
            label.text = value
            chip.visibility = View.VISIBLE
        }
    }

    private fun bindLabeled(view: TextView, labelRes: Int, value: String?) {
        if (value.isNullOrBlank()) {
            view.visibility = View.GONE
        } else {
            view.text = "${getString(labelRes)}: $value"
            view.visibility = View.VISIBLE
        }
    }
}