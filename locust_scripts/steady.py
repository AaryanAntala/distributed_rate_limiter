from locust import FastHttpUser, task, between
import random

class SteadyLoadUser(FastHttpUser):
    """
    Creates a gentle, steady baseline of traffic.
    Validates CPU overhead and standard latencies without triggering massive blocks.
    """
    wait_time = between(0.1, 0.5)

    @task
    def steady_request(self):
        # Distribute traffic widely across 1000 users so limits are rarely hit
        user_id = f"steady_user_{random.randint(1, 1000)}"
        
        # Uses FastHttpUser for maximum performance/minimum overhead in Locust
        with self.client.get(f"/api/request?user_id={user_id}", catch_response=True) as response:
            if response.status_code == 200:
                response.success()
            else:
                response.failure(f"Unexpected status: {response.status_code}")
