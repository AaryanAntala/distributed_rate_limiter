from locust import FastHttpUser, task, between
import random
import csv
import logging

class WikiReplayUser(FastHttpUser):
    """
    Replays a Zipfian distribution of internet traffic (e.g., from a CSV trace).
    This proves the system survives real-world "Heavy Tailed" traffic where
    a few power-users dominate the request logs.
    """
    wait_time = between(0.1, 1.0)
    users_pool = []

    def on_start(self):
        # Load the trace data into memory once when the user spawns
        if not WikiReplayUser.users_pool:
            try:
                with open("wiki_trace.csv", "r") as f:
                    reader = csv.reader(f)
                    for row in reader:
                        if row:
                            WikiReplayUser.users_pool.append(row[0])
                logging.info(f"Loaded {len(WikiReplayUser.users_pool)} real-world trace IDs.")
            except FileNotFoundError:
                # If no file exists, auto-generate a mockup Zipfian (heavy-tail) dataset
                logging.warning("No wiki_trace.csv found! Generating synthetic heavy-tail data...")
                
                # Create 1000 normal casual users
                pool = [f"casual_user_{random.randint(1, 500)}" for _ in range(1000)]
                
                # Inject 3 ultra-heavy power users (e.g. Google crawlers)
                pool.extend(["google_bot_1"] * 400)
                pool.extend(["power_user_2"] * 300)
                pool.extend(["data_scraper_3"] * 200)
                
                WikiReplayUser.users_pool = pool

    @task
    def replay_request(self):
        # Pick a user ID randomly from the pool. Because power users appear 
        # hundreds of times in the list, they will be selected way more often.
        user_id = random.choice(WikiReplayUser.users_pool)
        self.client.get(f"/api/request?user_id={user_id}")
