"""Single-device prototype. Listen to Tuya events, forward via FCM. No polling."""
import os, time, json, logging
from datetime import timedelta
from tuya_connector import TuyaOpenPulsar, TuyaCloudPulsarTopic
import firebase_admin
from firebase_admin import messaging

logging.basicConfig(level=logging.INFO, format='%(asctime)s %(levelname)s %(message)s')
# Credentials only on the server. Use GOOGLE_APPLICATION_CREDENTIALS for Firebase.
DEVICE = os.environ['TUYA_DEVICE_ID']
TOKEN = os.environ['FCM_TOKEN']

def parse(message):
    if isinstance(message, str): message = json.loads(message)
    if not isinstance(message, dict): return None
    if not message.get('bizCode') and isinstance(message.get('data'), dict): message = message['data']
    code = message.get('bizCode')
    if code not in ('deviceOnline','deviceOffline','online','offline'): return None
    data = message.get('bizData', message)
    device = data.get('devId') or data.get('deviceId')
    if device != DEVICE: return None
    stamp = data.get('time') or message.get('ts') or message.get('t') or int(time.time()*1000)
    stamp = int(stamp)
    if stamp < 10**11: stamp *= 1000
    return {'device_id': DEVICE, 'state': 'online' if code in ('deviceOnline','online') else 'offline', 'time': str(stamp)}

def receive(message):
    try:
        data = parse(message)
        if data is None: return
        result = messaging.send(messaging.Message(token=TOKEN, data=data, android=messaging.AndroidConfig(priority='high', ttl=timedelta(hours=24))))
        logging.info('Forwarded %s (%s)', data['state'], result)
    except Exception:
        logging.exception('Failed to forward event')

def main():
    firebase_admin.initialize_app()
    client = TuyaOpenPulsar(os.environ['TUYA_ACCESS_ID'], os.environ['TUYA_ACCESS_SECRET'], os.environ['TUYA_MQ_ENDPOINT'], TuyaCloudPulsarTopic.PROD)
    client.add_message_listener(receive)
    client.start()
    logging.info('Listener started; waiting for events')
    try:
        while True: time.sleep(60)
    except KeyboardInterrupt: pass
    finally: client.stop()

if __name__ == '__main__': main()
