"""Starts a Mirilla with two pretend cameras and a doorbell, for the emulator."""
import http.cookiejar, json, subprocess, sys, time, urllib.request

BASE = "http://127.0.0.1:8080"
VIDEO = "exec:ffmpeg -hide_banner -loglevel error -re -f lavfi -i %s:rate=10 -f lavfi -i sine -c:v libx264 -preset ultrafast -tune zerolatency -g 10 -pix_fmt yuv420p -c:a aac -rtsp_transport tcp -f rtsp {output}"
CAMERA = json.dumps({"app": {"modules": ["api", "rtsp", "exec"]}, "streams": {"one": VIDEO % "testsrc=size=640x480", "two": VIDEO % "testsrc2=size=1280x720"}})
sh = lambda *a: subprocess.run(a, check=True, capture_output=True, text=True).stdout.strip()
web = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))


def api(method, path, body):
    r = urllib.request.Request(BASE + path, method=method, data=json.dumps(body).encode())
    return json.load(web.open(r, timeout=60))


sh("docker", "network", "create", "test")
sh("docker", "run", "-d", "--name", "camera", "--network", "test", "alexxit/go2rtc:1.11.0", "go2rtc", "-config", CAMERA)
sh("docker", "run", "-d", "--name", "mirilla", "--network", "test", "-p", "8080:8080", "-p", "20005:20005/udp", "mirilla")
door = sh("docker", "network", "inspect", "test", "-f", "{{(index .IPAM.Config 0).Gateway}}")
subprocess.Popen([sys.executable, "test/doorbell.py", "heard.txt"], start_new_session=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
for _ in range(60):
    try:
        urllib.request.urlopen(BASE + "/healthz", timeout=2)
        break
    except OSError:
        time.sleep(1)
api("POST", "/api/setup", {"name": "ana", "password": "long enough"})
api("POST", "/api/cameras", {"name": "Pretend", "tz": "Europe/Madrid", "main": "rtsp://camera:8554/one"})
garden = api("POST", "/api/cameras", {"name": "Garden", "tz": "Europe/Sofia", "main": "rtsp://camera:8554/two", "sub": "rtsp://camera:8554/one", "doorbell": door, "talkPassword": "tapo password"})
api("PUT", f"/api/cameras/{garden['id']}/recording", {"record": True, "sensitivity": 9})
# Short files, so that some are finished when the tests want to watch them.
api("PUT", "/api/recording", {"days": 14, "before": 5, "after": 10, "minutes": 1, "size": "original"})
open("door.txt", "w").write(door)
