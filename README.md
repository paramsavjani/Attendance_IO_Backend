# Attendance IO Backend

RESTful API backend for the Attendance IO application. Built with Spring Boot and Kotlin, providing authentication, attendance tracking, analytics, and student management features.

## 🚀 Features

### 🔐 Authentication & Authorization
- **OAuth2 Integration** - Google OAuth2 authentication
- **Session Management** - Secure session handling with Spring Session
- **Mobile Auth Support** - Special authentication endpoints for mobile apps
- **JWT-like Sessions** - Long-lived sessions (30 days) with secure cookies

### 📊 Attendance Management
- **Mark Attendance** - Record present, absent, or cancelled classes
- **Attendance History** - Retrieve attendance records by date and subject
- **Subject Statistics** - Calculate attendance percentages per subject
- **Institute Attendance Sync** - Support for syncing with official institute records
- **Attendance Calculation** - Smart calculation considering institute attendance and manual entries

### 📈 Analytics
- **Overall Analytics** - Aggregate statistics across all semesters
- **Semester Analytics** - Detailed analytics per semester
- **Distribution Charts** - Attendance distribution across student population
- **Range Analysis** - Breakdown by attendance percentage ranges
- **Caching** - Optimized performance with Spring Cache
- **Database Views** - Pre-calculated views for fast queries

### 🔍 Search & Discovery
- **Student Search** - Search students by name or roll number
- **Attendance Lookup** - View any student's attendance history
- **Cross-semester Support** - Search across all semesters

### 📋 Subject & Timetable Management
- **Subject Management** - CRUD operations for subjects
- **Timetable Management** - Create and manage student timetables
- **Schedule Management** - Handle subject schedules and time slots
- **Semester Management** - Manage academic semesters

### 💬 Feedback System
- **Submit Feedback** - Students can submit bugs, feedback, or suggestions
- **Feedback Types** - Categorize feedback (BUG, FEEDBACK, SUGGESTION)
- **Feedback Storage** - Persistent storage in database

### 🔔 Push Notifications
- **FCM Integration** - Firebase Cloud Messaging for push notifications
- **Sleep Reminders** - Smart sleep reminder notifications based on first lecture
- **Priority Alerts** - Critical lecture notifications

### AI assistant, placements, and more
- **AI Assistant** - Chat about attendance, timetable, and institute information (including a public demo)
- **Class Polls** - Subject polls with voting and reports
- **Placements** - Season drives, results, and interview experiences
- **Alumni** - Search the alumni directory
- **Profile Pictures** - Uploaded student photos
- **Events** - App event tracking
- **Contributors** - Project contributor list

### ⚙️ Configuration
- **Environment-based Config** - Separate configs for dev and production
- **Database Auto-migration** - Automatic schema updates (DDL auto-update)
- **Timezone Support** - IST (Asia/Kolkata) timezone configuration
- **Health Checks** - Actuator endpoints for monitoring

## 🛠️ Tech Stack

- **Spring Boot 4.1.1** - Application framework
- **Kotlin 2.2.21** - Programming language
- **PostgreSQL** - Relational database
- **MongoDB** - Institute knowledge base used by the assistant
- **Spring Data JPA** - Database abstraction layer
- **Spring Security** - Authentication and authorization
- **Spring OAuth2 Client** - OAuth2 integration
- **Spring Session JDBC** - Session management
- **Spring Cache** - Caching framework
- **Hibernate** - ORM framework
- **Firebase Admin SDK** - Push notifications
- **Spring Actuator** - Application monitoring

## 📦 Prerequisites

- **Java 17+** (JDK)
- **PostgreSQL 14+**
- **MongoDB** (institute knowledge base for the assistant)
- **Gradle 8.14+** (or use the Gradle wrapper)
- **Firebase Service Account** JSON file (optional; for push notifications)

## 🚀 Installation & Setup

### 1. Clone the Repository

```bash
git clone https://github.com/paramsavjani/Attendance_IO_Backend.git
cd Attendance_IO_Backend
```

### 2. Configure Database

The default config uses the local `postgres` database (`jdbc:postgresql://localhost:5432/postgres`). You can create a dedicated database instead and point `SPRING_DATASOURCE_URL` at it.

### 3. Configure Environment Variables

`application.yaml` is already in the repo. Copy `.env.example` to `.env` and fill in your values:

```bash
cp .env.example .env
```

The ones you'll usually need:

```
SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5432/postgres
SPRING_DATASOURCE_USERNAME=postgres
SPRING_DATASOURCE_PASSWORD=your_password

SPRING_SECURITY_OAUTH2_CLIENT_REGISTRATION_GOOGLE_CLIENT_ID=your_google_client_id
SPRING_SECURITY_OAUTH2_CLIENT_REGISTRATION_GOOGLE_CLIENT_SECRET=your_google_client_secret

# JWT_SECRET must be at least 32 characters
JWT_SECRET=
FRONTEND_URL=http://localhost:8080
SPRING_DATA_MONGODB_URI=mongodb://localhost:27017/attendance
FIREBASE_SERVICE_ACCOUNT_PATH=path/to/firebase-service-account.json
```

See `.env.example` for the rest (class dates, MinIO, the assistant, and so on).

### 4. Firebase Setup (Optional)

1. Download Firebase service account JSON file
2. Place it in the project root, or set `FIREBASE_SERVICE_ACCOUNT_PATH` in `.env`

### 5. Run the Application

The default (dev) config listens on port **8081**. The `prod` profile listens on **8080**.

**Using start.sh** (loads `.env`, then runs Gradle):
```bash
./start.sh
```

**Using Gradle:**
```bash
./gradlew bootRun
```

**Using JAR:**
```bash
./gradlew bootJar
java -jar build/libs/attendance-io-backend-0.0.1-SNAPSHOT.jar
```

**Using Docker:**

The image health check and `EXPOSE` assume port 8080, so use the production profile (or map 8081 if you run the default profile):

```bash
docker build -t attendance-io-backend .
docker run -p 8080:8080 \
  -e SPRING_PROFILES_ACTIVE=prod \
  -e SPRING_DATASOURCE_URL=... \
  -e SPRING_DATASOURCE_USERNAME=... \
  -e SPRING_DATASOURCE_PASSWORD=... \
  attendance-io-backend
```

### 6. Run the Tests

```bash
./gradlew test
```

The tests need no database or API keys. `CollegeKnowledgeLiveTest` runs against a real MongoDB only when `KB_MONGO_URI` is set, and is skipped otherwise. The same `./gradlew test` runs in GitHub Actions (`.github/workflows/test.yml`) on every pull request and on every push to `master`.

## 📁 Project Structure

```
attendance-io-backend/
├── src/
│   └── main/
│       ├── kotlin/com/attendanceio/api/
│       │   ├── application/          # Business logic (App Actions)
│       │   │   ├── agent/
│       │   │   ├── alumni/
│       │   │   ├── analytics/
│       │   │   ├── attendance/
│       │   │   ├── placement/
│       │   │   ├── poll/
│       │   │   ├── search/
│       │   │   ├── student/
│       │   │   ├── subject/
│       │   │   └── timetable/
│       │   ├── config/               # Configuration classes
│       │   │   ├── SecurityConfig.kt
│       │   │   ├── CorsConfig.kt
│       │   │   ├── CacheConfig.kt
│       │   │   └── AuthDebugFilter.kt
│       │   ├── controller/           # REST controllers
│       │   │   ├── agent/
│       │   │   ├── alumni/
│       │   │   ├── analytics/
│       │   │   ├── attendance/
│       │   │   ├── authentication/
│       │   │   ├── contributor/
│       │   │   ├── event/
│       │   │   ├── feedback/
│       │   │   ├── placement/
│       │   │   ├── poll/
│       │   │   ├── search/
│       │   │   ├── semester/
│       │   │   ├── student/
│       │   │   ├── subject/
│       │   │   └── timetable/
│       │   ├── model/                # Data models
│       │   │   ├── analytics/
│       │   │   ├── attendance/
│       │   │   ├── feedback/
│       │   │   ├── schedule/
│       │   │   ├── search/
│       │   │   ├── semester/
│       │   │   ├── student/
│       │   │   ├── subject/
│       │   │   └── timetable/
│       │   ├── repository/           # Data access layer
│       │   │   ├── analytics/
│       │   │   ├── attendance/
│       │   │   ├── feedback/
│       │   │   ├── schedule/
│       │   │   ├── semester/
│       │   │   ├── student/
│       │   │   ├── subject/
│       │   │   └── timetable/
│       │   └── service/              # Services
│       │       ├── SleepReminderService.kt
│       │       ├── FcmNotificationService.kt
│       │       ├── ClassCalculationService.kt
│       │       └── ...
│       └── resources/
│           ├── application.yaml      # Development config
│           └── application-prod.yaml # Production config
├── scripts/                          # SQL scripts
├── Dockerfile                         # Docker configuration
├── build.gradle.kts                  # Gradle build file
├── .env.example                      # Environment variable template
└── start.sh                          # Loads .env and runs ./gradlew bootRun
```

## 🔒 Security

- **OAuth2 Authentication** - Google OAuth2 for user authentication
- **Session-based Auth** - Secure HTTP-only cookies
- **CORS Configuration** - Configured for frontend domain
- **CSRF** - Disabled; the API authenticates with session cookies and JWT
- **Secure Cookies** - HTTP-only, secure, same-site cookies in production

## 💾 Database

### Schema
The database schema is automatically managed by Hibernate with `ddl-auto: update`. Key tables include:

- `students` - Student information
- `subjects` - Subject details
- `semesters` - Semester information
- `attendance` - Attendance records
- `institute_attendance` - Official institute attendance
- `student_subject` - Student-subject relationships
- `student_timetable` - Student timetables
- `subject_schedule` - Subject schedules
- `feedback` - Feedback submissions
- `spring_session` - Session storage

### Database Views
- `student_attendance_analytics` - Pre-calculated analytics view for performance

## 🚀 Deployment

### Docker Deployment

1. **Build Docker Image:**
   ```bash
   docker build -t attendance-io-backend .
   ```

2. **Run Container:**
   ```bash
   docker run -d \
     -p 8080:8080 \
     -e SPRING_PROFILES_ACTIVE=prod \
     -e SPRING_DATASOURCE_URL=... \
     -e SPRING_DATASOURCE_USERNAME=... \
     -e SPRING_DATASOURCE_PASSWORD=... \
     attendance-io-backend
   ```

3. **Using Docker Compose** (create `docker-compose.yml`):
   ```yaml
   version: '3.8'
   services:
     backend:
       build: .
       ports:
         - "8080:8080"
       environment:
         - SPRING_PROFILES_ACTIVE=prod
         - SPRING_DATASOURCE_URL=jdbc:postgresql://db:5432/attendance_io
         - SPRING_DATASOURCE_USERNAME=postgres
         - SPRING_DATASOURCE_PASSWORD=password
     db:
       image: postgres:14
       environment:
         - POSTGRES_DB=attendance_io
         - POSTGRES_USER=postgres
         - POSTGRES_PASSWORD=password
   ```

### Production Configuration

Set `SPRING_PROFILES_ACTIVE=prod` to use production configuration:
- Secure cookies enabled
- HTTPS required
- Production logging levels
- Database connection pooling

## 📊 Performance Optimizations

- **Spring Cache** - Caching for analytics endpoints
- **Database Views** - Pre-calculated views for complex queries
- **Batch Processing** - Efficient batch operations
- **Connection Pooling** - Optimized database connections
- **Indexes** - Database indexes on frequently queried columns

## 📄 License

Attendance IO is open source under the [MIT License](LICENSE).

## 📞 Support

For issues, questions, or feedback, please contact the development team.

---

Made with ❤️ for Attendance IO

**Authors:** Param Savjani, Nidhi Dodiya

