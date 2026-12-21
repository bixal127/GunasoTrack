# GunasoTrack: demo video script (about 5 minutes)

Record at 1080p, browser zoom 100%. Use the demo accounts (password `Demo@1234`). Have three browser profiles or
private windows ready so you can switch roles without signing out: **citizen**, **officer.ward5**,
**staff.ward5**. Keep the IDE open on the project for the last part.

| Time | Screen | What to say |
|---|---|---|
| **0:00 to 0:25** | Home page | "Citizens in Nepal report burst pipes, broken streetlights and garbage at ward offices, by phone or on Facebook. Complaints get lost, nobody owns them and nobody works to a deadline. GunasoTrack ('gunaso' means complaint) gives every complaint an owner, a deadline and a public ticket number. It's a prototype built around that real problem." |
| **0:25 to 1:15** | Sign in as **citizen** → *File a complaint*: category *Water pipe burst / no water*, Ward 5, a title like "Pipe burst near the school", location, description, one photo | "The citizen picks a category and ward. While typing, the form checks for similar open complaints nearby, so people can follow an existing one instead of filing a duplicate." Submit. "They get a ticket number. Behind the scenes the complaint was routed: the category gives the Water Supply department, and Ward 5's officer for that department gets it. Two deadlines started, in office hours only, from the category's SLA rule." |
| **1:15 to 1:40** | Private window → `/track` → paste the ticket number | "Anyone can track it without signing in, but the public page shows no names, contact details or description. It's rate limited, so ticket numbers can't be scraped." |
| **1:40 to 2:40** | **officer.ward5** → dashboard → open the complaint | "The officer sees it in the unassigned queue. The buttons come from the API's `allowed-actions`: only moves the state machine allows for this role and status." Click *Accept and assign* and pick Ram Thapa. Point at the countdown: "The SLA countdown skips nights, weekends and holidays." |
| **2:40 to 3:20** | **staff.ward5** → open it → *Start work*; switch to the **officer** → *Put on hold* (reason: "waiting for a replacement pipe") → *Resume work*; back to **staff.ward5** → *Ask the officer to mark it resolved* | "Putting a case on hold is the officer's call, with a reason. It pauses the clock and moves the deadline by the office time on hold. Field staff can't close a case themselves; they ask their officer." Switch to the officer → *Resolve* with a note of what was fixed. |
| **3:20 to 3:45** | **citizen** → notifications bell → the complaint → *Confirm it is fixed* → rate 4 stars | "The citizen was notified at every step. Notifications go out only after the change is saved; an email server being down can never undo a status change. The citizen confirms the fix and rates it. Unanswered fixes close automatically after seven days." |
| **3:45 to 4:15** | Sign in as **admin** → dashboard, then *Reports* → download the monthly PDF | "Management sees on-time share per department and ward, time to fix and satisfaction, from SQL aggregation queries, with a monthly PDF and a CSV export." |
| **4:15 to 4:45** | IDE: `ComplaintStateMachine`, then run `SlaSchedulerIntegrationTest` → `twoRunsAtOnceEscalateOnlyOnce` passes | "A scheduler checks deadlines every five minutes: at risk goes to the officer, overdue to the department head, critically late to the auditor. This test runs four escalation jobs at the same moment against a real MySQL; a conditional update and a unique key on complaint and level make sure exactly one escalation is recorded." |
| **4:45 to 5:00** | Swagger UI (`/swagger-ui.html`) | "Every page uses this REST API: one endpoint for all status changes, 404 for other wards' complaints, 409 when two officers clash. 285 automated tests, Docker, CI on every push. Thanks for watching." |

## Before recording

- Start from a fresh database with `SEED_DEMO_DATA=true` (it adds sample complaints, so the dashboards and the
  head's escalated queue have data), or use the live demo.
- Prepare a small photo of a pipe or road (JPEG/PNG/WebP, under 5 MB).
- Close notifications and other tabs; hide bookmarks.
- Do one dry run: the whole flow takes about 4 minutes of clicking.
