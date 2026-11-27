<?php
/**
 * Remote Tablet Manager - PHP Signaling & Command Backend
 * %100 Plesk (Windows IIS & Linux) ve cPanel Uyumlu Sürüm
 * (SQLite veya ek PHP eklentisi gerektirmez, tüm PHP sürümlerinde çalışır)
 */

error_reporting(E_ALL);
ini_set('display_errors', '0');

header('Content-Type: application/json; charset=utf-8');
header('Cache-Control: no-store, no-cache, must-revalidate, max-age=0');
header('Pragma: no-cache');
header('X-LiteSpeed-Cache-Control: no-cache');
header('Access-Control-Allow-Origin: *');
header('Access-Control-Allow-Methods: GET, POST, OPTIONS');
header('Access-Control-Allow-Headers: Content-Type, Authorization, X-Api-Key');

if (isset($_SERVER['REQUEST_METHOD']) && $_SERVER['REQUEST_METHOD'] === 'OPTIONS') {
    http_response_code(200);
    exit;
}

// ============================================================================
// GÜVENLİK ANAHTARI (Kendi belirlediğiniz anahtarı buraya yazın)
// ============================================================================
define('API_SECRET', 'YOUR_API_SECRET_KEY_HERE');

// Tarayıcıdan doğrudan açıldığında (Test amaçlı kontrol)
$rawInput = @file_get_contents('php://input');
$input = @json_decode($rawInput, true);
if (!is_array($input)) {
    $input = $_REQUEST;
}

$action = isset($input['action']) ? $input['action'] : (isset($_GET['action']) ? $_GET['action'] : '');

// API Anahtarı kontrolü
$providedKey = '';
if (isset($_SERVER['HTTP_X_API_KEY'])) {
    $providedKey = $_SERVER['HTTP_X_API_KEY'];
} elseif (isset($input['api_key'])) {
    $providedKey = $input['api_key'];
} elseif (isset($_GET['api_key'])) {
    $providedKey = $_GET['api_key'];
}

// Eğer tarayıcıdan parametresiz girildiyse sunucunun çalıştığını gösteren bilgi mesajı dön
// (IIS/Plesk'in HTTP 401/500 hata sayfası göstermesini engeller)
if ($action === '' && $providedKey === '') {
    $testFile = __DIR__ . '/_write_test.tmp';
    $canWrite = @file_put_contents($testFile, 'ok') !== false;
    if ($canWrite) {
        @unlink($testFile);
    }
    echo json_encode(array(
        'ok' => true,
        'status' => 'Remote Tablet Manager API Aktif ve Calisiyor!',
        'php_version' => PHP_VERSION,
        'folder_writable' => $canWrite,
        'note' => $canWrite
            ? 'Sunucu hazir! Mobil uygulamadan baglanabilirsiniz.'
            : 'UYARI: /remote klasorune yazma izni (Write permission) verilmeli!'
    ));
    exit;
}

if ($providedKey !== API_SECRET) {
    // IIS/Plesk özel hata sayfasını tetiklememek için 200 koduyla JSON hata dönüyoruz
    echo json_encode(array('ok' => false, 'error' => 'Unauthorized: API Key hatali'));
    exit;
}

// ============================================================================
// HIZLI DOSYA TABANLI VERİ DEPOSU (SQLite/MySQL Eklentisi Gerektirmez)
// ============================================================================
$storeFile = __DIR__ . '/remote_store.json';

function loadStore($file) {
    $default = array(
        'devices' => array(),
        'commands' => array(),
        'signals' => array()
    );
    if (!file_exists($file)) {
        return $default;
    }
    $fp = @fopen($file, 'r');
    if (!$fp) {
        return $default;
    }
    @flock($fp, LOCK_SH);
    $content = @stream_get_contents($fp);
    @flock($fp, LOCK_UN);
    @fclose($fp);

    $data = @json_decode($content, true);
    if (!is_array($data)) {
        return $default;
    }
    if (!isset($data['devices']) || !is_array($data['devices'])) $data['devices'] = array();
    if (!isset($data['commands']) || !is_array($data['commands'])) $data['commands'] = array();
    if (!isset($data['signals']) || !is_array($data['signals'])) $data['signals'] = array();
    return $data;
}

function saveStore($file, $data) {
    $fp = @fopen($file, 'c+');
    if (!$fp) {
        return false;
    }
    if (@flock($fp, LOCK_EX)) {
        @ftruncate($fp, 0);
        @rewind($fp);
        @fwrite($fp, json_encode($data));
        @fflush($fp);
        @flock($fp, LOCK_UN);
    }
    @fclose($fp);
    return true;
}

$now = time();
$store = loadStore($storeFile);

// 60 saniyeden eski komut ve sinyalleri temizle
$cleanCommands = array();
foreach ($store['commands'] as $cmd) {
    if (empty($cmd['delivered']) && ($now - (int)$cmd['created_at']) < 60) {
        $cleanCommands[] = $cmd;
    }
}
$store['commands'] = $cleanCommands;

$cleanSignals = array();
foreach ($store['signals'] as $sig) {
    if (empty($sig['consumed']) && ($now - (int)$sig['created_at']) < 60) {
        $cleanSignals[] = $sig;
    }
}
$store['signals'] = $cleanSignals;

switch ($action) {
    /**
     * 1. TABLET: Cihaz kaydı ve periyodik durum güncelleme (Heartbeat)
     */
    case 'heartbeat':
        $deviceId = isset($input['device_id']) ? trim($input['device_id']) : '';
        if ($deviceId === '') {
            echo json_encode(array('ok' => false, 'error' => 'device_id required'));
            break;
        }

        $existing = isset($store['devices'][$deviceId]) ? $store['devices'][$deviceId] : array();
        $installedApps = isset($input['installed_apps']) && is_array($input['installed_apps']) && count($input['installed_apps']) > 0
            ? $input['installed_apps']
            : (isset($existing['installed_apps']) ? $existing['installed_apps'] : array());

        $store['devices'][$deviceId] = array(
            'device_id' => $deviceId,
            'device_name' => isset($input['device_name']) ? $input['device_name'] : 'Tablet',
            'model' => isset($input['model']) ? $input['model'] : '',
            'battery_level' => isset($input['battery_level']) ? (int)$input['battery_level'] : 100,
            'is_charging' => !empty($input['is_charging']) ? 1 : 0,
            'kiosk_active' => !empty($input['kiosk_active']) ? 1 : 0,
            'pinned_package' => isset($input['pinned_package']) ? $input['pinned_package'] : '',
            'foreground_app' => isset($input['foreground_app']) ? $input['foreground_app'] : '',
            'screen_width' => isset($input['screen_width']) ? (int)$input['screen_width'] : 1280,
            'screen_height' => isset($input['screen_height']) ? (int)$input['screen_height'] : 800,
            'volume_level' => isset($input['volume_level']) ? (int)$input['volume_level'] : 50,
            'brightness_level' => isset($input['brightness_level']) ? (int)$input['brightness_level'] : 128,
            'installed_apps' => $installedApps,
            'last_frame_base64' => isset($existing['last_frame_base64']) ? $existing['last_frame_base64'] : '',
            'last_frame_at' => isset($existing['last_frame_at']) ? (int)$existing['last_frame_at'] : 0,
            'last_seen' => $now
        );

        // Bu cihaza ait bekleyen komutları çek
        $myCommands = array();
        foreach ($store['commands'] as &$cmd) {
            if ($cmd['target_device_id'] === $deviceId && empty($cmd['delivered'])) {
                $myCommands[] = $cmd;
                $cmd['delivered'] = 1;
            }
        }
        unset($cmd);

        // Bu cihaza ait bekleyen WebRTC sinyallerini çek
        $mySignals = array();
        foreach ($store['signals'] as &$sig) {
            if ($sig['receiver_id'] === $deviceId && empty($sig['consumed'])) {
                $mySignals[] = $sig;
                $sig['consumed'] = 1;
            }
        }
        unset($sig);

        saveStore($storeFile, $store);

        echo json_encode(array(
            'ok' => true,
            'server_time' => $now,
            'commands' => $myCommands,
            'signals' => $mySignals
        ));
        break;

    /**
     * 2. TELEFON (KONTROLCÜ): Tüm tabletleri ve durumlarını listele
     */
    case 'list_devices':
        $devicesList = array();
        foreach ($store['devices'] as $dev) {
            $devCopy = $dev;
            unset($devCopy['last_frame_base64']); // Liste boyutunu küçük tut
            $devCopy['is_online'] = ($now - (int)$dev['last_seen']) <= 15;
            if (!isset($devCopy['installed_apps'])) {
                $devCopy['installed_apps'] = array();
            }
            $devicesList[] = $devCopy;
        }
        echo json_encode(array(
            'ok' => true,
            'devices' => $devicesList,
            'server_time' => $now
        ));
        break;

    /**
     * 3. TELEFON -> TABLET: Tek bir cihaza veya TÜM cihazlara ("ALL") komut gönder
     */
    case 'send_command':
        $targetId = isset($input['target_device_id']) ? trim($input['target_device_id']) : '';
        $commandType = isset($input['command_type']) ? trim($input['command_type']) : '';
        $payload = isset($input['payload']) ? $input['payload'] : array();

        if ($targetId === '' || $commandType === '') {
            echo json_encode(array('ok' => false, 'error' => 'target_device_id and command_type required'));
            break;
        }

        $payloadJson = is_string($payload) ? $payload : json_encode($payload);
        $baseId = (int)(microtime(true) * 1000);

        if ($targetId === 'ALL') {
            $count = 0;
            foreach ($store['devices'] as $devId => $devObj) {
                $store['commands'][] = array(
                    'id' => $baseId + $count,
                    'target_device_id' => $devId,
                    'command_type' => $commandType,
                    'payload_json' => $payloadJson,
                    'created_at' => $now,
                    'delivered' => 0
                );
                $count++;
            }
            saveStore($storeFile, $store);
            echo json_encode(array('ok' => true, 'queued_for' => $count));
        } else {
            $store['commands'][] = array(
                'id' => $baseId,
                'target_device_id' => $targetId,
                'command_type' => $commandType,
                'payload_json' => $payloadJson,
                'created_at' => $now,
                'delivered' => 0
            );
            saveStore($storeFile, $store);
            echo json_encode(array('ok' => true, 'command_id' => $baseId));
        }
        break;

    /**
     * 4. WEBRTC SIGNALING: Offer / Answer / ICE Candidate değişimi
     */
    case 'send_signal':
        $senderId = isset($input['sender_id']) ? trim($input['sender_id']) : '';
        $receiverId = isset($input['receiver_id']) ? trim($input['receiver_id']) : '';
        $signalType = isset($input['signal_type']) ? trim($input['signal_type']) : '';
        $rawSig = isset($input['signal_data']) ? $input['signal_data'] : array();
        $signalData = is_string($rawSig) ? $rawSig : json_encode($rawSig);

        if ($senderId === '' || $receiverId === '' || $signalType === '') {
            echo json_encode(array('ok' => false, 'error' => 'sender_id, receiver_id, signal_type required'));
            break;
        }

        $store['signals'][] = array(
            'id' => (int)(microtime(true) * 1000),
            'sender_id' => $senderId,
            'receiver_id' => $receiverId,
            'signal_type' => $signalType,
            'signal_data' => $signalData,
            'created_at' => $now,
            'consumed' => 0
        );
        saveStore($storeFile, $store);
        echo json_encode(array('ok' => true));
        break;

    case 'poll_signals':
        $receiverId = isset($input['receiver_id']) ? trim($input['receiver_id']) : (isset($_GET['receiver_id']) ? trim($_GET['receiver_id']) : '');
        if ($receiverId === '') {
            echo json_encode(array('ok' => false, 'error' => 'receiver_id required'));
            break;
        }

        $mySignals = array();
        foreach ($store['signals'] as &$sig) {
            if ($sig['receiver_id'] === $receiverId && empty($sig['consumed'])) {
                $mySignals[] = $sig;
                $sig['consumed'] = 1;
            }
        }
        unset($sig);

        if (!empty($mySignals)) {
            saveStore($storeFile, $store);
        }
        echo json_encode(array('ok' => true, 'signals' => $mySignals));
        break;

    /**
     * 5. HIZLI HTTP EKRAN KARESİ AKTARIMI
     */
    case 'upload_frame':
        $deviceId = isset($input['device_id']) ? trim($input['device_id']) : '';
        $frameBase64 = isset($input['frame_base64']) ? $input['frame_base64'] : '';
        if ($deviceId === '' || $frameBase64 === '') {
            echo json_encode(array('ok' => false, 'error' => 'device_id and frame_base64 required'));
            break;
        }

        // Kareyi ayrı hafif dosyaya kaydet (ana JSON'u şişirmemek ve çok hızlı okuma/yazma için)
        $frameFile = __DIR__ . '/frame_' . preg_replace('/[^a-zA-Z0-9_-]/', '', $deviceId) . '.dat';
        @file_put_contents($frameFile, $frameBase64);

        if (isset($store['devices'][$deviceId])) {
            $store['devices'][$deviceId]['last_frame_at'] = $now;
            $store['devices'][$deviceId]['last_seen'] = $now;
        }

        $myCommands = array();
        foreach ($store['commands'] as &$cmd) {
            if ($cmd['target_device_id'] === $deviceId && empty($cmd['delivered'])) {
                $myCommands[] = $cmd;
                $cmd['delivered'] = 1;
            }
        }
        unset($cmd);

        saveStore($storeFile, $store);
        echo json_encode(array('ok' => true, 'commands' => $myCommands));
        break;

    case 'get_frame':
        $deviceId = isset($input['device_id']) ? trim($input['device_id']) : (isset($_GET['device_id']) ? trim($_GET['device_id']) : '');
        if (!isset($store['devices'][$deviceId])) {
            echo json_encode(array('ok' => false, 'error' => 'Device not found'));
            break;
        }
        $dev = $store['devices'][$deviceId];
        $frameFile = __DIR__ . '/frame_' . preg_replace('/[^a-zA-Z0-9_-]/', '', $deviceId) . '.dat';
        $dev['last_frame_base64'] = file_exists($frameFile) ? (string)@file_get_contents($frameFile) : '';
        echo json_encode(array('ok' => true, 'device' => $dev));
        break;

    default:
        echo json_encode(array(
            'ok' => true,
            'message' => 'Remote Tablet Manager API is running.'
        ));
        break;
}
