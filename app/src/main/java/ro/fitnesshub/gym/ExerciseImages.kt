package ro.fitnesshub.gym

import androidx.annotation.DrawableRes
import ro.fitnesshub.R

/**
 * Photos of the built-in exercises (res/drawable-nodpi/ex_*.webp), by exercise name.
 * Source: free-exercise-db (github.com/yuhonas/free-exercise-db), public domain (Unlicense);
 * the first frame of each exercise, cropped to 3:2 and resized to 360 x 240.
 * Custom exercises and the few built-in ones without a photo show their initial instead.
 */
object ExerciseImages {

    private val BY_NAME: Map<String, Int> = mapOf(
        "Barbell Bench Press" to R.drawable.ex_barbell_bench_press,
        "Incline Barbell Bench Press" to R.drawable.ex_incline_barbell_bench_press,
        "Decline Barbell Bench Press" to R.drawable.ex_decline_barbell_bench_press,
        "Dumbbell Bench Press" to R.drawable.ex_dumbbell_bench_press,
        "Incline Dumbbell Press" to R.drawable.ex_incline_dumbbell_press,
        "Machine Chest Press" to R.drawable.ex_machine_chest_press,
        "Cable Fly" to R.drawable.ex_cable_fly,
        "Dumbbell Fly" to R.drawable.ex_dumbbell_fly,
        "Pec Deck" to R.drawable.ex_pec_deck,
        "Push-up" to R.drawable.ex_push_up,
        "Deadlift" to R.drawable.ex_deadlift,
        "Barbell Row" to R.drawable.ex_barbell_row,
        "T-Bar Row" to R.drawable.ex_t_bar_row,
        "One-Arm Dumbbell Row" to R.drawable.ex_one_arm_dumbbell_row,
        "Pull-up" to R.drawable.ex_pull_up,
        "Chin-up" to R.drawable.ex_chin_up,
        "Lat Pulldown" to R.drawable.ex_lat_pulldown,
        "Straight-Arm Pulldown" to R.drawable.ex_straight_arm_pulldown,
        "Seated Cable Row" to R.drawable.ex_seated_cable_row,
        "Single-Arm Cable Row" to R.drawable.ex_single_arm_cable_row,
        "Chest-Supported T-Bar Row" to R.drawable.ex_chest_supported_t_bar_row,
        "Overhead Press" to R.drawable.ex_overhead_press,
        "Seated Dumbbell Shoulder Press" to R.drawable.ex_seated_dumbbell_shoulder_press,
        "Dumbbell Lateral Raise" to R.drawable.ex_dumbbell_lateral_raise,
        "Cable Lateral Raise" to R.drawable.ex_cable_lateral_raise,
        "Rear Delt Fly" to R.drawable.ex_rear_delt_fly,
        "Reverse Pec Deck" to R.drawable.ex_reverse_pec_deck,
        "Face Pull" to R.drawable.ex_face_pull,
        "Barbell Curl" to R.drawable.ex_barbell_curl,
        "Dumbbell Curl" to R.drawable.ex_dumbbell_curl,
        "Hammer Curl" to R.drawable.ex_hammer_curl,
        "Preacher Curl" to R.drawable.ex_preacher_curl,
        "Spider Curl" to R.drawable.ex_spider_curl,
        "Cable Curl" to R.drawable.ex_cable_curl,
        "Triceps Pushdown" to R.drawable.ex_triceps_pushdown,
        "Overhead Cable Triceps Extension" to R.drawable.ex_overhead_cable_triceps_extension,
        "Overhead Dumbbell Triceps Extension" to R.drawable.ex_overhead_dumbbell_triceps_extension,
        "Skull Crusher" to R.drawable.ex_skull_crusher,
        "Close-Grip Bench Press" to R.drawable.ex_close_grip_bench_press,
        "Dips" to R.drawable.ex_dips,
        "Back Squat" to R.drawable.ex_back_squat,
        "Front Squat" to R.drawable.ex_front_squat,
        "Leg Press" to R.drawable.ex_leg_press,
        "Hack Squat" to R.drawable.ex_hack_squat,
        "Bulgarian Split Squat" to R.drawable.ex_bulgarian_split_squat,
        "Leg Extension" to R.drawable.ex_leg_extension,
        "Romanian Deadlift" to R.drawable.ex_romanian_deadlift,
        "Lying Leg Curl" to R.drawable.ex_lying_leg_curl,
        "Seated Leg Curl" to R.drawable.ex_seated_leg_curl,
        "Barbell Hip Thrust" to R.drawable.ex_barbell_hip_thrust,
        "Cable Glute Kickback" to R.drawable.ex_cable_glute_kickback,
        "Standing Calf Raise" to R.drawable.ex_standing_calf_raise,
        "Seated Calf Raise" to R.drawable.ex_seated_calf_raise,
        "Hanging Leg Raise" to R.drawable.ex_hanging_leg_raise,
        "Cable Crunch" to R.drawable.ex_cable_crunch,
    )

    /** The photo for [exerciseName], or null when there is none. */
    @DrawableRes
    fun forName(exerciseName: String): Int? = BY_NAME[exerciseName]
}
