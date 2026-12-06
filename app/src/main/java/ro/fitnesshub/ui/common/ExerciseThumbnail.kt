package ro.fitnesshub.ui.common

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ro.fitnesshub.gym.ExerciseImages

/**
 * The exercise's photo in a circle. Exercises without a photo (custom ones) show their first letter.
 * The photos are small files packed in the app (res/drawable-nodpi), so no network is needed.
 */
@Composable
fun ExerciseThumbnail(name: String, modifier: Modifier = Modifier, size: Dp = 44.dp) {
    val image = ExerciseImages.forName(name)
    val shape = Modifier.size(size).clip(CircleShape)
    if (image != null) {
        Image(
            painter = painterResource(image),
            contentDescription = null, // the name is always shown next to it
            contentScale = ContentScale.Crop,
            modifier = modifier.then(shape),
        )
    } else {
        Box(
            contentAlignment = Alignment.Center,
            modifier = modifier.then(shape).background(MaterialTheme.colorScheme.surfaceContainerHighest),
        ) {
            Text(
                name.trim().take(1).uppercase(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
