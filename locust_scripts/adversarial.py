from locust import FastHttpUser, task, constant

class AdversarialAttacker(FastHttpUser):
    """
    Simulates aggressive drift-inducing traffic.
    Has no deliberate wait time — spams requests as fast as the network allows.
    """
    wait_time = constant(0)

    @task
    def attack_request(self):
        # Always uses the exact same user ID to deliberately trigger
        # state drift in LOCAL strategy or Retry Contention in OPTIMISTIC strategy.
        user_id = "attacker_001"
        
        with self.client.get(f"/api/request?user_id={user_id}", catch_response=True) as response:
            text = response.text
            if "allowed" in text.lower():
                # We expect them to get blocked eventually. If allowed, mark success.
                response.success()
            elif "exceeded" in text.lower():
                # We actually WANT this to be marked as "success" for our research analysis,
                # because it means the rate limiter is working successfully.
                response.success()
            else:
                response.failure(f"Unknown API behavior: {text}")
