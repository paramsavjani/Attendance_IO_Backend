package com.attendanceio.api.model.student

import com.attendanceio.api.model.BaseEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Table

@Entity
@Table(name = "student")
class DMStudent : BaseEntity() {
    @Column(name = "name")
    var name: String? = null
    
    @Column(name = "sid", unique = true, nullable = false)
    var sid: String = ""
    
    @Column(name = "phone")
    var phone: String? = null
    
    @Column(name = "email", unique = true)
    var email: String? = null
    
    @Column(name = "google_id", unique = true)
    var googleId: String? = null
    
    /** The photo shown everywhere: [uploadedPictureUrl] when set, else [googlePictureUrl]. */
    @Column(name = "picture_url")
    var pictureUrl: String? = null

    /** Google account photo, refreshed on every login. */
    @Column(name = "google_picture_url")
    var googlePictureUrl: String? = null

    /** Photo the student uploaded themselves; login never overwrites it. */
    @Column(name = "uploaded_picture_url")
    var uploadedPictureUrl: String? = null

    @Column(name = "sleep_duration_hours", nullable = false)
    var sleepDurationHours: Int = 8 // Default 8 hours
    
    @Column(name = "fcm_token")
    var fcmToken: String? = null

    /** Send daily reminder at 6 PM IST. */
    @Column(name = "daily_reminder_at_18", nullable = false)
    var dailyReminderAt18: Boolean = false

    /** Send daily reminder at 8 PM IST. */
    @Column(name = "daily_reminder_at_20", nullable = false)
    var dailyReminderAt20: Boolean = false

    /** Send daily reminder at 10 PM IST. */
    @Column(name = "daily_reminder_at_22", nullable = false)
    var dailyReminderAt22: Boolean = false

    /**
     * If true, send reminder 5 minutes after each lecture ends if attendance not marked. Default true.
     */
    @Column(name = "after_lecture_reminder_enabled", nullable = false)
    var afterLectureReminderEnabled: Boolean = true

    /**
     * Push when a classmate asks a poll in one of this student's subjects. The column carries a
     * database default so ddl-auto can add it to a table that already has rows.
     */
    @Column(name = "poll_notifications_enabled", nullable = false, columnDefinition = "boolean not null default true")
    var pollNotificationsEnabled: Boolean = true

    /** Push for new placement updates (new companies, shortlists, results). See PlacementNotificationService. */
    @Column(name = "placement_notifications_enabled", nullable = false, columnDefinition = "boolean not null default true")
    var placementNotificationsEnabled: Boolean = true

    /** The student's quote from the 2027 batch yearbook, imported from the yearbook sheet. */
    @Column(name = "quote", columnDefinition = "TEXT")
    var quote: String? = null

    /** The semester this student said they have no subjects in (an internship, say), so the app stops asking for them. */
    @Column(name = "no_subjects_semester_id")
    var noSubjectsSemesterId: Long? = null
}
