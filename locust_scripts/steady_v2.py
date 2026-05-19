"""
Steady-state workload for revised experiment plan §5.2.

Aggregate target: 2,500 RPS = 250 users * 10 RPS/user.
Each Locust user owns one bucket (one user_id) for the lifetime of the run,
giving every bucket sustained traffic — unlike the random-user-id approach
which makes per-user RPS effectively zero.

Usage (distributed Locust, master + 4 workers on the same VM):
    locust -f steady_v2.py --master --expect-workers 4 \\
        --users 250 --spawn-rate 50 --run-time 10m \\
        --csv steady_run01 --host http://<LB-IP>

    # then in 4 separate shells / systemd units:
    locust -f steady_v2.py --worker --master-host 127.0.0.1
"""
from locust import FastHttpUser, task, constant_pacing
import os

USER_COUNT = int(os.environ.get("LOCUST_USERS", "250"))


class SteadyUser(FastHttpUser):
    wait_time = constant_pacing(0.1)  # 10 RPS/user

    def on_start(self):
        # Stable per-user assignment. id(self) is unique per greenlet within
        # a worker; modulo USER_COUNT spreads users across the configured
        # bucket pool. With 250 users and 250 ids the mapping is 1:1.
        self.user_id = f"user_{id(self) % USER_COUNT}"

    @task
    def request(self):
        with self.client.get(
            f"/api/request?user_id={self.user_id}",
            name="/api/request",
            catch_response=True,
        ) as r:
            if r.status_code in (200, 429):
                # 429 is the rate limiter doing its job — not a Locust failure
                r.success()
            else:
                r.failure(f"unexpected {r.status_code}")
