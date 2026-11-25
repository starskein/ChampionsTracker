package com.pokechampions.tracker.core.designsystem.component

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 로컬 번들 에셋(`assets/icons/species_{speciesId}_{formId}.png`)에서
 * 포켓몬 아이콘을 로드해 표시하는 공용 컴포넌트.
 *
 * - 100% 오프라인 동작 (네트워크 요청 없음)
 * - [LruCache]로 디코딩된 비트맵을 캐싱해 스크롤 성능 유지
 * - 에셋이 없거나 [USE_SPRITE_ASSETS]를 비활성화하면 원형 이니셜 아바타로 안전 폴백
 */
@Composable
fun PokemonIcon(
    speciesId: Int,
    formId: Int = 0,
    contentDescription: String = "",
    size: Dp = 36.dp,
    badgeNumber: Int? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val bitmap = remember(speciesId, formId) {
        if (PokemonIconCache.USE_SPRITE_ASSETS) {
            PokemonIconCache.load(context, speciesId, formId)
        } else {
            null
        }
    }

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = contentDescription.ifBlank { "#$speciesId" },
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            FallbackSpeciesAvatar(
                label = contentDescription.firstOrNull()?.toString() ?: speciesId.toString(),
                size = size,
            )
        }

        if (badgeNumber != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size((size * 0.42f).coerceAtLeast(14.dp))
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = badgeNumber.toString(),
                    color = Color.White,
                    fontSize = 9.sp,
                    lineHeight = 9.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun FallbackSpeciesAvatar(
    label: String,
    size: Dp,
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            fontWeight = FontWeight.Bold,
        )
    }
}

private object PokemonIconCache {
    /** 추후 스토어 심사 등에서 스프라이트를 비활성화할 때 이 플래그만 false로 전환합니다. */
    const val USE_SPRITE_ASSETS = true

    private const val MAX_CACHE_ENTRIES = 160
    private val cache = LruCache<String, ImageBitmap>(MAX_CACHE_ENTRIES)
    private val missing = HashSet<String>()

    fun load(context: Context, speciesId: Int, formId: Int): ImageBitmap? {
        val primaryKey = "${speciesId}_$formId"
        cache.get(primaryKey)?.let { return it }
        if (primaryKey in missing) return null

        val loaded = decodeAsset(context, "icons/species_${speciesId}_$formId.png")
            ?: if (formId != 0) decodeAsset(context, "icons/species_${speciesId}_0.png") else null

        if (loaded != null) {
            cache.put(primaryKey, loaded)
        } else {
            missing.add(primaryKey)
        }
        return loaded
    }

    private fun decodeAsset(context: Context, path: String): ImageBitmap? = runCatching {
        context.assets.open(path).use { stream ->
            BitmapFactory.decodeStream(stream)?.asImageBitmap()
        }
    }.getOrNull()
}
