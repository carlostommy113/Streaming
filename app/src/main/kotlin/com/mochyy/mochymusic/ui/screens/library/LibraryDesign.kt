// building blocks for the library tab and its sub screens, reusing the search rebuild's colors, field and glass top bar so the two tabs' headers collapse the same way

package com.mochyy.mochymusic.ui.screens.library

import androidx.compose.ui.res.stringResource
import com.mochyy.mochymusic.ui.component.containerTransformSource
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.ui.component.HomeTrackRow
import com.mochyy.mochymusic.ui.component.lookCover
import com.mochyy.mochymusic.ui.theme.CircleShape
import com.mochyy.mochymusic.ui.theme.InterFontFamily
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.em
import com.mochyy.mochymusic.ui.screens.search.SearchColors
import com.mochyy.mochymusic.ui.screens.search.SearchHorizontalPadding
import com.mochyy.mochymusic.ui.screens.search.SearchTitleBlockHeight
import com.mochyy.mochymusic.ui.theme.RoundedCornerShape
import com.mochyy.mochymusic.ui.theme.squarable
import com.mochyy.mochymusic.ui.utils.resize
import kotlinx.coroutines.launch
import com.mochyy.mochymusic.ui.component.RemoteFocus

/** Title + subtitle block height, for the collapsing header on Library screens. */
val LibraryTitleBlockHeight: Dp = SearchTitleBlockHeight + 16.dp

// small shared pieces

@Composable
fun LibraryRule(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = SearchHorizontalPadding)
            .height(1.dp)
            .background(SearchColors.Divider),
    )
}

@Composable
fun LibrarySectionTitle(text: String, modifier: Modifier = Modifier) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = SearchHorizontalPadding)
            .clip(RoundedCornerShape(16.dp))
            .background(
                Brush.horizontalGradient(
                    listOf(Color(0x33FF5C9A), Color(0x148B6CFF), Color.Transparent),
                ),
            )
            .padding(horizontal = 12.dp, vertical = 9.dp),
    ) {
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(20.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(Color(0xFFFF5C9A)),
        )
        Spacer(Modifier.width(10.dp))
        Text(text = text, color = SearchColors.Primary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    }
}

// artwork whose size comes entirely from the caller's modifier for grid cells of unknown width, not a wrapper around search artwork because its own size call collapses the cell, and always a rounded square since the library has no circular artwork anywhere
@Composable
fun LibraryGridArtwork(
    url: String?,
    modifier: Modifier = Modifier,
    corner: Dp = 12.dp,
    round: Boolean = false,
) {
    Box(
        modifier = modifier
            .clip(if (round) CircleShape else RoundedCornerShape(corner))
            .background(SearchColors.TileHigh),
        contentAlignment = Alignment.Center,
    ) {
        if (url != null) {
            AsyncImage(
                model = url.resize(400, 400),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.lookCover().fillMaxSize(),
            )
        } else {
            Icon(
                painter = painterResource(R.drawable.music_note),
                contentDescription = null,
                tint = SearchColors.Secondary,
                modifier = Modifier.fillMaxSize(0.35f),
            )
        }
    }
}

// pinned

// a pinned item is artwork only with no label, with a 3 wide grid and a 9 item cap the art alone identifies it and nine captions would be noise
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryPinnedTile(
    thumbnailUrl: String?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** a pinned album or playlist opens growing out of its tile, as from Home */
    sharedElementKey: String? = null,
) {
    Box(
        modifier = modifier
            .aspectRatio(1f)
            .containerTransformSource(key = sharedElementKey, cornerRadius = 18.dp, coverUrl = thumbnailUrl)
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.verticalGradient(listOf(Color(0xFF24202A), SearchColors.TileHigh)),
            )
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = RemoteFocus,
                onClick = onClick,
                onLongClick = onLongClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (thumbnailUrl != null) {
            AsyncImage(
                model = thumbnailUrl.resize(300, 300),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.lookCover().fillMaxSize(),
            )
        } else {
            Icon(
                painter = painterResource(R.drawable.music_note),
                contentDescription = null,
                tint = SearchColors.Secondary,
                modifier = Modifier.size(26.dp),
            )
        }
    }
}

// category and wide cards

// two real covers fanned and tucked into the bottom right corner of a card so it shows what's really in that category, filled from the right and drawing nothign when there are no covers, front replaces the first cover with art of the list's own
@Composable
private fun LibraryCoverStack(
    covers: List<String?>,
    modifier: Modifier = Modifier,
    tile: Dp = 46.dp,
    round: Boolean = false,
    front: (@Composable (Modifier) -> Unit)? = null,
) {
    val shown = remember(covers) { covers.filterNotNull().take(2) }
    if (shown.isEmpty() && front == null) return
    val back = if (front != null) shown.firstOrNull() else shown.getOrNull(1)
    val corner = if (round) tile / 2 else tile * 0.22f

    Box(modifier = modifier.size(width = tile * 1.55f, height = tile)) {
        // Back cover first, so the front one overlaps it.
        if (back != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .size(tile)
                    .graphicsLayer {
                        alpha = 0.55f
                        rotationZ = if (round) 0f else -9f
                    },
            ) {
                LibraryGridArtwork(url = back, corner = corner, round = round, modifier = Modifier.fillMaxSize())
            }
        }
        val frontModifier = Modifier
            .align(Alignment.CenterEnd)
            .size(tile)
            .graphicsLayer { rotationZ = if (round) 0f else 7f }
        if (front != null) {
            front(frontModifier.clip(if (round) CircleShape else RoundedCornerShape(corner)))
        } else {
            Box(modifier = frontModifier) {
                LibraryGridArtwork(url = shown[0], corner = corner, round = round, modifier = Modifier.fillMaxSize())
            }
        }
    }
}

/** The big grey count on every Library card. */
private val LibraryCountStyleCache = com.mochyy.mochymusic.ui.theme.headingTextStyle(
    TextStyle(fontWeight = FontWeight.Bold, fontSize = 34.sp, lineHeight = 36.sp, letterSpacing = (-0.03).em),
)
private val LibraryCountStyle: TextStyle get() = LibraryCountStyleCache.current()

/** A card's label, a step above its count. */
@Composable
private fun LibraryCardLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        color = SearchColors.Primary,
        fontSize = 15.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

@Composable
private fun LibraryCount(count: Int, large: Boolean = false) {
    Text(
        text = count.toString(),
        color = SearchColors.Secondary,
        style = if (large) LibraryCountStyle.copy(fontSize = 46.sp, lineHeight = 48.sp) else LibraryCountStyle,
        maxLines = 1,
    )
}

/** Centred placeholder for a screen or section with nothing in it. */
@Composable
fun LibraryEmptyState(modifier: Modifier = Modifier, text: String = stringResource(R.string.lib_nothing_to_show)) {
    Box(
        modifier = modifier.fillMaxWidth().padding(vertical = 56.dp, horizontal = SearchHorizontalPadding),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = SearchColors.Secondary,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

// one of the half width cards for songs, playlists, albums, artists and one per service music was imported from, the name sits on top and the count reads big under it so the numbers lien up down the grid
@Composable
fun LibraryCategoryCard(
    title: String,
    count: Int,
    covers: List<String?>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: (@Composable () -> Unit)? = null,
    /** Artists: their covers are circles. */
    roundCovers: Boolean = false,
    cardHeight: Dp = 132.dp,
) {
    Box(
        modifier = modifier
            .height(cardHeight)
            .clip(RoundedCornerShape(16.dp))
            .background(
                Brush.linearGradient(
                    listOf(Color(0xFF251727), Color(0xFF17151D), Color(0xFF101015)),
                ),
            )
            .border(1.dp, Color(0x33FF5C9A), RoundedCornerShape(16.dp))
            .shadow(10.dp, RoundedCornerShape(16.dp), clip = false)
            .clickable(onClick = onClick),
    ) {
        // the covers sit flush in the corner and run past the card's edge, the clip above crops them which gives the tucked in look instead of a floating thumbnail
        LibraryCoverStack(
            covers = covers,
            round = roundCovers,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .offset(x = 12.dp, y = 16.dp),
            tile = 70.dp,
        )

        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 16.dp, top = 16.dp, end = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (icon != null) {
                    icon()
                    Spacer(modifier = Modifier.width(6.dp))
                }
                LibraryCardLabel(title)
            }
            LibraryCount(count, large = cardHeight >= 160.dp)
        }
    }
}

/** A deliberately asymmetric collection layout: one hero shelf and a stack of smaller shelves. */
@Composable
fun LibraryBentoGrid(entries: List<LibraryCardEntry>, modifier: Modifier = Modifier) {
    if (entries.size < 4) {
        LibraryCardGrid(entries, modifier)
        return
    }
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = SearchHorizontalPadding),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(214.dp),
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp),
        ) {
            val hero = entries[0]
            LibraryCategoryCard(
                title = hero.title,
                count = hero.count,
                covers = hero.covers,
                onClick = hero.onClick,
                icon = hero.icon,
                roundCovers = hero.roundCovers,
                cardHeight = 214.dp,
                modifier = Modifier.weight(1.2f),
            )
            Column(
                modifier = Modifier.weight(0.8f),
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp),
            ) {
                entries.subList(1, 3).forEach { entry ->
                    LibraryCategoryCard(
                        title = entry.title,
                        count = entry.count,
                        covers = entry.covers,
                        onClick = entry.onClick,
                        icon = entry.icon,
                        roundCovers = entry.roundCovers,
                        cardHeight = 102.dp,
                        modifier = Modifier.fillMaxWidth().weight(1f),
                    )
                }
            }
        }
        val last = entries[3]
        LibraryCategoryCard(
            title = last.title,
            count = last.count,
            covers = last.covers,
            onClick = last.onClick,
            icon = last.icon,
            roundCovers = last.roundCovers,
            cardHeight = 96.dp,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Summary block for the library landing page, separate from Mochy's category grid. */
@Composable
fun LibraryCollectionOverview(
    songs: Int,
    albums: Int,
    artists: Int,
    playlists: Int,
    modifier: Modifier = Modifier,
) {
    val total = songs + albums + artists + playlists
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = SearchHorizontalPadding)
            .clip(RoundedCornerShape(24.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF30203C), Color(0xFF17131E))))
            .border(1.dp, Color(0x4DFF5C9A), RoundedCornerShape(24.dp))
            .padding(18.dp),
    ) {
        Text("Tu colección", color = SearchColors.Primary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text("$total elementos listos para escuchar", color = SearchColors.Secondary, fontSize = 13.sp)
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
            listOf("Canciones" to songs, "Álbumes" to albums, "Artistas" to artists, "Listas" to playlists).forEach { (label, value) ->
                Column(
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(Color(0x33110D16)).padding(9.dp),
                ) {
                    Text(value.toString(), color = SearchColors.Primary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text(label, color = SearchColors.Secondary, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** The full-width cards: "Recently added" and "Liked". */
@Composable
fun LibraryWideCard(
    title: String,
    // null for a card whose title says it all, like All history
    count: Int?,
    covers: List<String?>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** a card that opens a playlist page (Liked, Downloaded...) grows into it, as from Home */
    sharedElementKey: String? = null,
    /** a cover of the list's own in front of the stack (Liked songs); it fills the modifier given */
    art: (@Composable (Modifier) -> Unit)? = null,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(126.dp)
            .containerTransformSource(
                key = sharedElementKey,
                cornerRadius = 18.dp,
                coverUrl = covers.firstOrNull { it != null },
            )
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.horizontalGradient(
                    listOf(Color(0xFF201827), Color(0xFF15141B), Color(0xFF111116)),
                ),
            )
            .border(1.dp, Color(0x268B6CFF), RoundedCornerShape(18.dp))
            .shadow(10.dp, RoundedCornerShape(18.dp), clip = false)
            .clickable(onClick = onClick),
    ) {
        LibraryCoverStack(
            covers = covers,
            tile = 76.dp,
            front = art,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .offset(x = 12.dp, y = 16.dp),
        )

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 16.dp, bottom = 16.dp, end = 130.dp),
        ) {
            LibraryCardLabel(title)
            if (count != null) LibraryCount(count)
        }
    }
}

// list rows

// a row in the a to z lists drawn exactly like home's track rows with a soft highlight while pressed and no more button since a long press opens the menu, the playing song gets home's playing indicator
@Composable
fun LibraryListRow(
    title: String,
    subtitle: String?,
    thumbnailUrl: String?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    isActive: Boolean = false,
    isPlaying: Boolean = false,
    /** Artists: a round picture. */
    round: Boolean = false,
    /** A playlist's "playlist-<id>": its page opens growing out of this cover, as from Home. */
    sharedElementKey: String? = null,
    /** A song's id: marks the row when the song is downloaded or an imported file. */
    songId: String? = null,
) {
    HomeTrackRow(
        thumbnailUrl = thumbnailUrl,
        title = title,
        subtitle = subtitle,
        isActive = isActive,
        isPlaying = isPlaying,
        onClick = onClick,
        onLongClick = onLongClick,
        onMoreClick = null,
        coverShape = if (round) CircleShape else LibraryRowCoverShape,
        songId = songId,
        coverModifier = Modifier.containerTransformSource(
            key = sharedElementKey,
            cornerRadius = if (round) LibraryRowCoverSize / 2 else LibraryRowCoverCorner,
            coverUrl = thumbnailUrl,
        ),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = SearchHorizontalPadding, vertical = 3.dp),
    )
}

/** Home's row cover, so the Library's rows match it exactly. */
private val LibraryRowCoverCorner = 14.dp
private val LibraryRowCoverSize = 54.dp
private val LibraryRowCoverShape by squarable { RoundedCornerShape(LibraryRowCoverCorner) }

/** The header above each section of an A-Z list: its letter, kana row, initial... */
@Composable
fun LibraryLetterHeader(label: String, modifier: Modifier = Modifier) {
    Text(
        text = label,
        color = SearchColors.Primary,
        style = TextStyle(
            fontFamily = InterFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 22.sp,
            letterSpacing = (-0.03).em,
        ),
        modifier = modifier.padding(horizontal = SearchHorizontalPadding, vertical = 10.dp),
    )
}

/** Play and shuffle above the Albums and Recently-added grids: the playlist page's pill and circle */
@Composable
fun LibraryPlayBar(
    onPlay: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = SearchHorizontalPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        com.mochyy.mochymusic.ui.component.detail.PlayPill(isPlaying = false, onClick = onPlay)
        Spacer(modifier = Modifier.width(9.dp))
        com.mochyy.mochymusic.ui.component.detail.CircleAction(
            icon = R.drawable.shuffle,
            contentDescription = stringResource(R.string.shuffle),
            onClick = onMore,
            spinOnClick = true,
        )
    }
}
