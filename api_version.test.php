<?php
/**
 * 极安 APP 版本检查
 *  读同目录 app_version.json（不存在则用默认值），返回 {ok,version,url,changelog,force}
 */
header('Content-Type: application/json; charset=utf-8');
header('Access-Control-Allow-Origin: *');

$default = [
    'version'   => '1.0',
    'url'       => 'https://seesun.eu.org',
    'changelog' => '暂无更新说明',
    'force'     => 0,
];
$cfgFile = __DIR__ . '/app_version.json';
if (is_file($cfgFile)) {
    $cfg = json_decode(file_get_contents($cfgFile), true);
    if (is_array($cfg)) { $default = array_merge($default, $cfg); }
}
echo json_encode(array_merge(['ok' => 1], $default), JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES);
