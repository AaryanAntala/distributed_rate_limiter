"""
Adversarial workload for revised experiment plan §5.3.

All Locust users target a single user_id (`hot_user`), driving 3,000 RPS
into one bucket. Bucket refills at 1,000 tokens/s, so steady-state block
rate is ~67%. This is the contention regime the experiment is designed to
expose: max WATCH/EXEC collisions for OPTIMISTIC, max drift opportunity
for LOCAL, atomic baseline for LUA.

Usage (distributed Locust, master + 4 workers on the same VM):
    locust -f adversarial_v2.py --master --expect-workers 4 \\
        --users 150 --spawn-rate 50 --run-time 10m \\
        --csv adv_run01 --host http://<LB-IP>

    # then in 4 separate shells / systemd units:
    locust -f adversarial_v2.py --worker --master-host 127.0.0.1
"""
from locust import FastHttpUser, task, constant_pacing

HOT_USER = "hot_user"


class AdversarialUser(FastHttpUser):
    wait_time = constant_pacing(0.05)  # 20 RPS/user → 150 users = 3,000 RPS

    @task
    def request(self):
        with self.client.get(
            f"/api/request?user_id={HOT_USER}",
            name="/api/request",
            catch_response=True,
        ) as r:
            if r.status_code in (200, 429):
                r.success()
            else:
                r.failure(f"unexpected {r.status_code}")
