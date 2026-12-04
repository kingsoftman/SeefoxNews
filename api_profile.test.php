<?php
/**
 * 极安 APP「我的」资料接口
 *  GET  ?device_id=xxx   -> {ok,nickname,avatar}
 *  POST {device_id,nickname,avatar(base64, 可空)} -> {ok,avatar}
 * 头像存 public/avatars/<device>.jpg，返回可直接访问的 URL。
 */
header('Content-Type: application/json; charset=utf-8');
header('Access-Control-Allow-Origin: *');
header('Access-Control-Allow-Headers: Content-Type');

const DB_DSN  = 'mysql:host=127.0.0.1;port=3306;dbname=badoucms;charset=utf8mb4';
const DB_USER = 'badoucms';
const DB_PASS = 'BadouCms2026x';
const BASE_URL = 'https://seesun.eu.org';
const AVATAR_DIR = 'D:/EmpireServer/web/public/avatars';

try {
    $db = new PDO(DB_DSN, DB_USER, DB_PASS, [PDO::ATTR_ERRMODE => PDO::ERRMODE_EXCEPTION]);

    $db->exec("CREATE TABLE IF NOT EXISTS bd_app_user (
        id INT AUTO_INCREMENT PRIMARY KEY,
        device_id VARCHAR(64) NOT NULL,
        nickname VARCHAR(64) DEFAULT '',
        avatar VARCHAR(512) DEFAULT '',
        updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
        UNIQUE KEY uk_device (device_id)
    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");

    $method = $_SERVER['REQUEST_METHOD'] ?? 'GET';

    if ($method === 'GET') {
        $device = trim($_GET['device_id'] ?? '');
        if ($device === '') { echo json_encode(['ok' => 0, 'msg' => 'no device'], JSON_UNESCAPED_UNICODE); exit; }
        $st = $db->prepare("SELECT nickname, avatar FROM bd_app_user WHERE device_id = ? LIMIT 1");
        $st->execute([$device]);
        $row = $st->fetch(PDO::FETCH_ASSOC) ?: ['nickname' => '', 'avatar' => ''];
        echo json_encode(['ok' => 1, 'nickname' => $row['nickname'], 'avatar' => $row['avatar']], JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES);
        exit;
    }

    $raw = file_get_contents('php://input');
    $in = json_decode($raw, true);
    if (!is_array($in)) { echo json_encode(['ok' => 0, 'msg' => 'bad body'], JSON_UNESCAPED_UNICODE); exit; }

    $device = mb_substr(trim($in['device_id'] ?? ''), 0, 64, 'UTF-8');
    if ($device === '') { echo json_encode(['ok' => 0, 'msg' => 'no device'], JSON_UNESCAPED_UNICODE); exit; }

    $nickname = mb_substr(trim($in['nickname'] ?? ''), 0, 64, 'UTF-8');
    $avatarUrl = '';

    if (!empty($in['avatar'])) {
        $b64 = preg_replace('/^data:image\/\w+;base64,/', '', $in['avatar']);
        $bin = base64_decode($b64, true);
        if ($bin === false || strlen($bin) < 100 || strlen($bin) > 4 * 1024 * 1024) {
            echo json_encode(['ok' => 0, 'msg' => 'bad avatar'], JSON_UNESCAPED_UNICODE); exit;
        }
        if (!is_dir(AVATAR_DIR)) { @mkdir(AVATAR_DIR, 0775, true); }
        $safe = preg_replace('/[^A-Za-z0-9_-]/', '', $device);
        $file = AVATAR_DIR . '/' . $safe . '.jpg';
        file_put_contents($file, $bin);
        @chmod($file, 0644);
        $avatarUrl = BASE_URL . '/avatars/' . $safe . '.jpg?v=' . time();
    }

    $st = $db->prepare("SELECT avatar FROM bd_app_user WHERE device_id = ? LIMIT 1");
    $st->execute([$device]);
    $old = $st->fetchColumn() ?: '';

    $up = $db->prepare("INSERT INTO bd_app_user (device_id, nickname, avatar) VALUES (?,?,?)
        ON DUPLICATE KEY UPDATE nickname = VALUES(nickname), avatar = IF(VALUES(avatar) = '', avatar, VALUES(avatar))");
    $up->execute([$device, $nickname, $avatarUrl]);

    if ($avatarUrl === '') {
        $chk = $db->prepare("SELECT avatar FROM bd_app_user WHERE device_id = ? LIMIT 1");
        $chk->execute([$device]);
        $avatarUrl = $chk->fetchColumn() ?: $old;
    }

    echo json_encode(['ok' => 1, 'nickname' => $nickname, 'avatar' => $avatarUrl], JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES);
} catch (Exception $e) {
    echo json_encode(['ok' => 0, 'msg' => 'db error'], JSON_UNESCAPED_UNICODE);
}
