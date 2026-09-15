package dev.vayou.core.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * The colour of an artist's initial, chosen from their name.
 *
 * An artist has no cover and never will, so the letter is the only thing that tells one tile from
 * the next at a glance. One colour for all of them turns an alphabetical list into a column of
 * identical discs; a colour per name gives the eye something to land on while scrolling, and the
 * same name always lands on the same one — from the name itself, so nothing has to be stored and a
 * list reordered or filtered keeps every artist the colour they had.
 *
 * The letter and not the tile. The tile is the same grey every leading square in the app is, and
 * colouring it would make a row of artists the loudest thing on a screen that is mostly covers.
 *
 * Not the accent either: amber means *this opens into something* everywhere else, and it would say
 * that seven times over while saying nothing about who they are.
 */
fun avatarToneFor(name: String): Color {
    // Twice around, because a hash is as readily negative as positive and the first modulo keeps
    // the sign.
    val index = (name.hashCode() % AvatarTones.size + AvatarTones.size) % AvatarTones.size
    return AvatarTones[index]
}

/**
 * Six, which is enough that two neighbours rarely share one and few enough that the set reads as a
 * palette rather than as a random colour each time.
 *
 * All at one depth, chosen to be read *as ink* on the grey tile in both themes — mid tones, which
 * are the only ones that clear both a near-white container and a near-black one. A set picked to
 * look well on white alone goes invisible the moment the app is dark.
 */
private val AvatarTones = listOf(
    Color(0xFF2E9E8F),
    Color(0xFF4E86D6),
    Color(0xFF8E6FD0),
    Color(0xFFD2607E),
    Color(0xFF5EA352),
    Color(0xFFC08A2E),
)
