# Rate Limiter Dashboard

A comprehensive, real-time dashboard for monitoring and managing distributed rate limiting systems. Built with modern web technologies to provide deep insights into rate limiting performance, algorithm comparison, and traffic analytics.

![Dashboard Preview](public/screenshots/dashboard-preview.png)

## 🚀 Features

- **Dashboard**: requests per second, share of rejected requests, keys over the limit, traffic of the last 5 minutes, busiest keys. Updated every 5 seconds.
- **Keys**: create, regenerate, disable and delete API keys, also several at once, with a usage chart. API keys can be restricted to some rate limit keys. Active keys with their limits. Access log with filters and CSV export.
- **Configuration**: default limit, limits for groups of keys (`user:*`) and for single keys. Look up which limit applies to a key. Test mode, which refuses nothing. Templates, and import and export as CSV or JSON.
- **Scheduling**: limits for certain times, and emergency limits that end by themselves.
- **Adaptive**: what the adaptive rules did to each key, how your services say they are doing, and manual overrides.
- **Changes**: who changed what and when.
- **Load testing**: the server sends itself real requests. Five patterns, timeout, headers, algorithm, stop, saved setups, response times.
- **Algorithms**: compare the algorithms side by side with the same simulated traffic.
- **Analytics**: traffic of the last 70 days, custom periods, CSV and JSON export, scheduled reports.

Dark and light mode, usable on phones. `Ctrl K` opens the page search; Alt+D, Alt+A, Alt+C, Alt+L and Alt+K on the dashboard open Dashboard, Algorithms, Configuration, Load testing and Keys.

## 🛠 Technology Stack

### Frontend
- **React 19** - Modern React with hooks and concurrent features
- **TypeScript** - Type-safe development with excellent IDE support
- **Vite** - Fast build tool with hot module replacement
- **Tailwind CSS** - Utility-first CSS framework with custom design system
- **shadcn/ui** - High-quality, accessible UI component library
- **Recharts** - Composable charting library for React
- **Sonner** - Beautiful toast notifications
- **Lucide React** - Consistent icon library

### Development Tools
- **ESLint** - Code linting with modern rules
- **TypeScript** - Static type checking

### Backend Integration
- **REST API** - HTTP-based API communication
- **Real-time Polling** - Live data updates every 5 seconds
- **Error Handling** - Robust error handling with user feedback
- **Authentication** - Login with an admin account; the token is kept until the tab is closed
- **CORS Support** - Cross-origin resource sharing configuration

## 🔌 Backend Integration Architecture

### Real Backend APIs (✅ Production Ready)

The dashboard connects to a sentinelflow backend running on **http://localhost:8080** with the following features:

#### **Dashboard Page** (`/`)
- **Status**: ✅ **Fully Connected to Real Backend**
- **Data Source**: `/metrics` endpoint (polled every 5 seconds via AppContext)
- **Traffic**: difference between two polls, kept for 5 minutes (`src/lib/traffic.ts`)
- **Active keys**: `/admin/keys`, every 10 seconds
- **Limits tab**: `/api/ratelimit/adaptive/{key}/status`, every 30 seconds

#### **Adaptive Rate Limiting Page** (`/adaptive`) 🆕
- **Status**: ✅ **Fully Connected to Real Backend**
- **Endpoints**:
  - `GET /api/ratelimit/adaptive/{key}/status` - Get adaptive status with reasoning
  - `GET /api/ratelimit/adaptive/config` - Get adaptive configuration
  - `POST /api/ratelimit/adaptive/{key}/override` - Set manual override
  - `DELETE /api/ratelimit/adaptive/{key}/override` - Remove override
- **Features**:
  - Real-time adaptive configuration display
  - Key status table with mode (STATIC/ADAPTIVE/LEARNING/OVERRIDE)
  - Reasoning of the adaptive rules
  - Manual override controls for emergency intervention
  - Auto-refresh every 30 seconds
- **New in v1.2**: Integrated with backend adaptive rate limiting engine

#### **Configuration Page** (`/configuration`)
- **Status**: ✅ **Fully Connected to Real Backend**
- **Endpoints**:
  - `GET /api/ratelimit/config` - Fetch current configuration
  - `POST /api/ratelimit/config/keys/{key}` - Update key-specific config
  - `POST /api/ratelimit/config/patterns/{pattern}` - Update pattern config
  - `DELETE /api/ratelimit/config/keys/{key}` - Remove key config
- **Features**: CRUD operations for global, per-key, and pattern-based configurations

#### **Keys Page** (`/api-keys`)
- **Status**: ✅ **Fully Connected to Real Backend**
- **Endpoints**: `/admin/api-keys`, `/admin/access-log`, `GET /admin/keys`, `GET /metrics`, `POST /api/ratelimit/config/keys/{key}`, `POST /admin/keys/reset`
- **Note**: API keys are what callers sign in with, active keys are what is limited. Keys from `API_KEYS` are listed but can only be changed on the server.

#### **Load Testing Page** (`/load-testing`)
- **Status**: ✅ **Fully Connected to Real Backend**
- **Endpoints**: `/api/load-tests`, `/current`, `/{id}/stop`, `/results`, `/setups`

#### **Analytics Page** (`/analytics`)
- **Status**: ✅ **Fully Connected to Real Backend**
- **Endpoints**: `/api/analytics/report`, `/api/analytics/schedules`, `/api/analytics/reports`
- **Data**: per minute for 3 hours, per 5 minutes for 3 days, per half hour for 70 days. Per key for the 500 first keys of each hour, the rest is counted together.

#### **Alerts Page** (`/alerts`)
- **Status**: ✅ **Fully Connected to Real Backend**
- **Endpoints**: `/api/alerts`, `/{id}/test`

#### **Blocked Page** (`/blocked`)
- **Status**: ✅ **Fully Connected to Real Backend**
- **Endpoints**: `GET /admin/abuse/blocked`, `POST /admin/abuse/unblock`

### Educational Features

#### **Algorithms Page** (`/algorithms`)
- **Status**: 🎓 **Educational Client-Side Simulation**
- **Purpose**: Interactive algorithm comparison and visualization
- **Implementation**: `AlgorithmSimulator` class with accurate algorithm logic
- **Use Case**: Learning tool for understanding rate limiting behavior
- **Note**: Intentionally client-side (not a backend integration gap)

### Proxy Configuration

The frontend uses Vite's development proxy to route API calls:

```typescript
// vite.config.ts
export default defineConfig({
  server: {
    proxy: {
      '/api': 'http://localhost:8080',
      '/actuator': 'http://localhost:8080',
      '/admin': 'http://localhost:8080',
      '/metrics': 'http://localhost:8080',
    }
  }
})
```

**Benefits**:
- Same-origin requests (no CORS in development)
- Seamless backend switching via env variables
- Hot-reload with backend updates

### Data Flow Architecture

```
┌─────────────────┐         ┌──────────────────┐         ┌─────────────────┐
│   Dashboard     │         │   Vite Proxy     │         │   Spring Boot   │
│   (React App)   │────────▶│   localhost:5173 │────────▶│   Backend       │
│   Port 5173     │  HTTP   │                  │  HTTP   │   Port 8080     │
└─────────────────┘         └──────────────────┘         └─────────────────┘
                                                                    │
                                                                    ▼
                                                           ┌─────────────────┐
                                                           │   Redis         │
                                                           │   Port 6379     │
                                                           └─────────────────┘

AppContext (React)
  └─► Poll /metrics every 5s
       └─► Update realtimeMetrics state
            └─► Dashboard consumes via useApp() hook

LoadTesting Page
  └─► POST /api/load-tests (runs in the background)
       └─► Poll /api/load-tests/current every second
            └─► POST /api/load-tests/{id}/stop to end it early

Configuration Page
  └─► GET/POST/DELETE /api/ratelimit/config/*
       └─► Backend updates ConfigurationResolver
            └─► Returns current config state
```

## 🚀 Quick Start

The released JAR and the Docker image contain the dashboard, at `http://localhost:8080`. The steps below are for working on the dashboard itself.

### Prerequisites
- **Node.js 22.13+** and npm
- **Java 25** for backend (required for real data)
- **Docker** (optional, for Redis)
- A sentinelflow backend running on `localhost:8080`

### Development Workflow

#### 1. Start the Backend (Required)

```bash
# From project root
cd sentinelflow

# Start Redis (optional - backend has in-memory fallback)
docker-compose up -d redis

# Start Spring Boot backend
./mvnw spring-boot:run

# Backend will start on http://localhost:8080
# Wait for "Started SentinelFlowApplication" message
```

#### 2. Start the Frontend

```bash
# Navigate to dashboard directory
cd examples/web-dashboard

# Install dependencies (first time only)
npm install

# Start development server
npm run dev

# Frontend will start on http://localhost:5173
# Vite proxy automatically routes /api, /actuator, /admin, /metrics to backend
```

#### 3. Verify Connection

1. Open http://localhost:5173 in your browser
2. Check the **Health Status** banner at the top of the Dashboard
   - ✅ Green: "Connected to backend API" (Redis: UP)
   - ❌ Red: "Backend API unavailable"
3. Observe real metrics updating every 5 seconds

### Quick Test

Generate some traffic to see live data:

```bash
# In a new terminal, make some rate limit requests
curl -X POST http://localhost:8080/api/ratelimit/check \
  -H "Content-Type: application/json" \
  -d '{"key":"test-user-1","tokens":1,"apiKey":"your-api-key"}'

# Repeat several times and watch Dashboard update
# You should see:
# - Active keys increase
# - Requests per second change
# - Traffic chart move
# - Latest traffic show the key
```

### Installation

```bash
# Clone the repository
git clone <repository-url>
cd sentinelflow/examples/web-dashboard

# Install dependencies
npm install

# Start development server (backend must be running first!)
npm run dev
```

The application will be available at `http://localhost:5173`

### Backend Requirements

The dashboard expects a rate limiter backend with the following endpoints:

#### Rate Limiting API
- `POST /api/ratelimit/check` - Check rate limit for a key
- `GET /api/ratelimit/config` - Get current configuration
- `POST /api/ratelimit/config/keys/{key}` - Update key-specific config
- `POST /api/ratelimit/config/patterns/{pattern}` - Update pattern config
- `DELETE /api/ratelimit/config/keys/{key}` - Remove key config

#### Adaptive Rate Limiting API 🆕
- `GET /api/ratelimit/adaptive/{key}/status` - Get adaptive status with reasoning
- `GET /api/ratelimit/adaptive/config` - Get adaptive configuration
- `POST /api/ratelimit/adaptive/{key}/override` - Set manual override
- `DELETE /api/ratelimit/adaptive/{key}/override` - Remove manual override

#### Admin API
- `GET /admin/keys` - Get active keys and statistics
- `/admin/api-keys` - Manage API keys
- `GET /admin/access-log` - The latest checks

#### Analytics API
- `GET /api/analytics/report` - Traffic in a period
- `/api/analytics/schedules`, `/api/analytics/reports` - Scheduled reports

#### Load Test API
- `/api/load-tests` - Start, follow and stop load tests, saved setups

#### Monitoring API
- `GET /metrics` - System metrics and performance data (polled every 5s)
- `GET /actuator/health` - Health check endpoint

See backend documentation for complete API reference.

## 📁 Project Structure

```
src/
├── components/           # Reusable React components
│   ├── ui/              # shadcn/ui base components
│   ├── layout/          # Page frame, sidebar and page search
│   ├── dashboard/       # Dashboard-specific components
│   ├── limits/          # Forms and tables for limits
│   └── scheduling/      # Schedule forms
├── contexts/            # React context providers
├── hooks/               # Custom React hooks
├── lib/                 # Utility functions and configurations
├── pages/               # Page-level components
├── services/            # API service layers
├── types/               # TypeScript type definitions
├── utils/               # Helper functions and simulators
└── App.tsx             # Main application component
```

## 🔧 Configuration

### Environment Variables
```bash
# Backend API base URL (default: http://localhost:8080)
VITE_API_BASE_URL=http://localhost:8080

# Enable development features
VITE_DEV_MODE=true
```

### Vite Configuration
The project uses Vite with:
- React SWC plugin for fast compilation
- Path aliases (@/* for src/*)
- Development server on port 5173

### Theme Customization
The design system is built on Tailwind CSS with custom tokens:
- CSS custom properties for colors and spacing
- Light/dark theme support
- Responsive breakpoints
- Custom animations and transitions

## 📊 Performance Features

### Real-time Updates
- 5-second polling interval for live metrics
- Optimized re-renders with React.memo and useMemo
- Background updates without UI blocking

### Algorithm Simulation
- Accurate implementations of all major rate limiting algorithms
- Configurable traffic patterns (steady, bursty, spike, custom)
- Real-time visualization with 60-point sliding window
- Performance metrics calculation (rejection rate, response time, efficiency)

### Load Testing
- Real HTTP requests sent by the server, not by the browser
- Response times at 50, 95 and 99%
- The last 30 tests are kept on the server

## 🛡 Security Features

- **Input Validation**: Client-side validation with server-side verification
- **XSS Protection**: Sanitized user inputs and safe HTML rendering
- **CORS Handling**: Proper cross-origin request configuration
- **Authentication**: Login with an admin account; the token is kept until the tab is closed
- **Rate Limiting**: Built-in protection against API abuse

## 🚀 Deployment

### Development
```bash
npm run dev
```

### Production Build
```bash
npm run build
npm run preview
```

### Docker (Optional)
```dockerfile
FROM node:24-alpine
WORKDIR /app
COPY package*.json ./
RUN npm ci --only=production
COPY . .
RUN npm run build
EXPOSE 8080
CMD ["npm", "run", "preview"]
```

## 📖 API Integration

The dashboard integrates with a sentinelflow backend. See [API.md](../../docs/API.md) for:
- Complete API endpoint documentation
- Request/response schemas
- Authentication requirements
- Error handling guidelines
- Backend setup instructions

## 📸 Dashboard Screenshots

### 📊 Live Monitoring Dashboard
![Dashboard](public/screenshots/dashboard-preview.png)
Requests per second, rejected requests, active and busiest keys.

### 🧪 Load Testing Interface
![Load Testing](public/screenshots/load-testing-preview.png)
Let the server send itself traffic and see how much gets through.

### ⚙️ Configuration Management
![Configuration](public/screenshots/configuration-preview.png)
Default limit, limits for groups of keys and for single keys.

### 🔑 Keys
![Keys](public/screenshots/api-keys-preview.png)
API keys, active keys and the access log.

### 📈 Analytics & Trends
![Analytics](public/screenshots/analytics-preview.png)
Traffic of the last 70 days with exports and scheduled reports.

### 🧮 Algorithm Comparison
![Algorithms](public/screenshots/algorithms-preview.png)
Interactive educational tool for understanding and comparing rate limiting algorithms.

## 🤝 Contributing

1. Fork the repository
2. Create a feature branch (`git checkout -b feature/amazing-feature`)
3. Commit changes with conventional commits (`git commit -m 'feat: add amazing feature'`)
4. Push to branch (`git push origin feature/amazing-feature`)
5. Open a Pull Request

### Commit Convention
- `feat:` - New features
- `fix:` - Bug fixes
- `docs:` - Documentation updates
- `style:` - Code formatting
- `refactor:` - Code restructuring
- `test:` - Test additions/updates
- `chore:` - Maintenance tasks

## 📄 License

This project is licensed under the MIT License - see the [LICENSE](../../LICENSE.md) file for details.

## 🙏 Acknowledgments

- [shadcn/ui](https://ui.shadcn.com/) for the excellent component library
- [Recharts](https://recharts.org/) for beautiful, composable charts
- [Tailwind CSS](https://tailwindcss.com/) for the utility-first CSS framework
- [Lucide](https://lucide.dev/) for the comprehensive icon library
