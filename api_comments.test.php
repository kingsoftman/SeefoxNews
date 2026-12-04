<?php
/**
 * 极安 APP 评论接口
 *  GET  ?title=xxx           -> 该文章下的评论（含他人）
 *  GET  ?device_id=xxx&mine=1 -> 我发过的评论
 *  POST {device_id,title,content,nickname} -> {ok,id}
 */
header('Content-Type: application/json; charset=utf-8');
header('Access-Control-Allow-Origin: *');
header('Access-Control-Allow-Headers: Content-Type');

const DB_DSN  = 'mysql:host=127.0.0.1;port=3306;dbname=badoucms;charset=utf8mb4';
const DB_USER = 'badoucms';
const DB_PASS = 'BadouCms2026x';

try {
    $db = new PDO(DB_DSN, DB_USER, DB_PASS, [PDO::ATTR_ERRMODE => PDO::ERRMODE_EXCEPTION]);

    $db->exec("CREATE TABLE IF NOT EXISTS bd_app_comment (
        id INT AUTO_INCREMENT PRIMARY KEY,
        device_id VARCHAR(64) NOT NULL,
        news_title VARCHAR(255) NOT NULL,
        content TEXT,
        nickname VARCHAR(64) DEFAULT '',
        status TINYINT DEFAULT 1,
        created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
        KEY idx_title (news_title(191)),
        KEY idx_device (device_id)
    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");

    $method = $_SERVER['REQUEST_METHOD'] ?? 'GET';

    if ($method === 'GET') {
        $device = trim($_GET['device_id'] ?? '');
        $mine = isset($_GET['mine']);
        if ($mine && $device !== '') {
            $st = $db->prepare("SELECT id, news_title AS title, content, nickname, UNIX_TIMESTAMP(created_at)*1000 AS created_at
                FROM bd_app_comment WHERE device_id = ? AND status = 1 ORDER BY id DESC LIMIT 200");
            $st->execute([$device]);
        } else {
            $title = trim($_GET['title'] ?? '');
            if ($title === '') { echo json_encode(['ok' => 0, 'msg' => 'no title'], JSON_UNESCAPED_UNICODE); exit; }
            $st = $db->prepare("SELECT id, news_title AS title, content, nickname, UNIX_TIMESTAMP(created_at)*1000 AS created_at
                FROM bd_app_comment WHERE news_title = ? AND status = 1 ORDER BY id ASC LIMIT 200");
            $st->execute([$title]);
        }
        echo json_encode(['ok' => 1, 'comments' => $st->fetchAll(PDO::FETCH_ASSOC)], JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES);
        exit;
    }

    $in = json_decode(file_get_contents('php://input'), true);
    if (!is_array($in)) { echo json_encode(['ok' => 0, 'msg' => 'bad body'], JSON_UNESCAPED_UNICODE); exit; }
    $device = mb_substr(trim($in['device_id'] ?? ''), 0, 64, 'UTF-8');
    $title = mb_substr(trim($in['title'] ?? ''), 0, 255, 'UTF-8');
    $content = mb_substr(trim($in['content'] ?? ''), 0, 2000, 'UTF-8');
    $nick = mb_substr(trim($in['nickname'] ?? ''), 0, 64, 'UTF-8');
    if ($device === '' || $title === '' || $content === '') {
        echo json_encode(['ok' => 0, 'msg' => 'missing field'], JSON_UNESCAPED_UNICODE); exit;
    }
    $st = $db->prepare("INSERT INTO bd_app_comment (device_id, news_title, content, nickname) VALUES (?,?,?,?)");
    $st->execute([$device, $title, $content, $nick]);
    echo json_encode(['ok' => 1, 'id' => (int)$db->lastInsertId()], JSON_UNESCAPED_UNICODE);
} catch (Exception $e) {
    echo json_encode(['ok' => 0, 'msg' => 'db error'], JSON_UNESCAPED_UNICODE);
}
