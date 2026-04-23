from locust import FastHttpUser, task, between, LoadTestShape
import random

class BurstLoadUser(FastHttpUser):
    """
    Simulates users hitting the API with a small wait time.
    The real magic happens in the BurstShape below.
    """
    wait_time = between(0.5, 2.0)

    @task
    def burst_request(self):
        user_id = f"burst_user_{random.randint(1, 5000)}"
        self.client.get(f"/api/request?user_id={user_id}")

class BurstShape(LoadTestShape):
    """
    Controls the Locust user count dynamically to simulate a 3-stage traffic spike:
    1. Baseline (low traffic)
    2. VIRAL SPIKE (immediate jump to 500 users)
    3. Cooldown (drops back to baseline)
    """
    stages = [
        {"duration": 30, "users": 10, "spawn_rate": 2},       # Baseline for 30s
        {"duration": 90, "users": 500, "spawn_rate": 100},    # Virality: 500 users spawn almost instantly!
        {"duration": 180, "users": 10, "spawn_rate": 50},     # Drops back down
    ]

    def tick(self):
        run_time = self.get_run_time()
        for stage in self.stages:
            if run_time < stage["duration"]:
                tick_data = (stage["users"], stage["spawn_rate"])
                return tick_data
        return None
