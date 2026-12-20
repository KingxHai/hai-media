<?php
// Netflix Top 10 per land (officiële wekelijkse cijfers van netflix.com/tudum/top10), klein gemaakt voor de app.
// Bron: all-weeks-countries.tsv (~33 MB, alle weken sinds 2021). We bewaren alleen de nieuwste week per land.
// Cache: top10-cache.json naast dit script; ouder dan 6 uur → na het antwoord op de achtergrond verversen.
header('Content-Type: application/json; charset=utf-8');
header('Access-Control-Allow-Origin: *');
header('Cache-Control: public, max-age=3600');

$cache = __DIR__ . '/top10-cache.json';
$maxAge = 6 * 3600;

function refresh($cache) {
    $tmp = tempnam(sys_get_temp_dir(), 'nf');
    $fh = fopen($tmp, 'w');
    $ch = curl_init('https://www.netflix.com/tudum/top10/data/all-weeks-countries.tsv');
    curl_setopt_array($ch, [
        CURLOPT_FILE => $fh, CURLOPT_FOLLOWLOCATION => true, CURLOPT_TIMEOUT => 120, CURLOPT_ENCODING => '',
        CURLOPT_USERAGENT => 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Safari/537.36',
        CURLOPT_HTTPHEADER => ['Accept: text/tab-separated-values,text/plain,*/*', 'Referer: https://www.netflix.com/tudum/top10'],
    ]);
    $ok = curl_exec($ch);
    $code = curl_getinfo($ch, CURLINFO_HTTP_CODE);
    curl_close($ch); fclose($fh);
    if (!$ok || $code != 200) { @unlink($tmp); return "netflix $code"; }

    // Eerste ronde: nieuwste week per land. Tweede ronde: die week bewaren.
    $latest = [];
    $in = fopen($tmp, 'r'); fgets($in);
    while (($l = fgets($in)) !== false) {
        $c = explode("\t", rtrim($l, "\r\n"));
        if (count($c) < 7) continue;
        $iso = $c[1]; $week = $c[2];
        if (!isset($latest[$iso]) || strcmp($week, $latest[$iso]) > 0) $latest[$iso] = $week;
    }
    rewind($in); fgets($in);
    $out = [];
    while (($l = fgets($in)) !== false) {
        $c = explode("\t", rtrim($l, "\r\n"));
        if (count($c) < 7 || $c[2] !== ($latest[$c[1]] ?? '')) continue;
        $iso = $c[1];
        if (!isset($out[$iso])) $out[$iso] = ['name' => $c[0], 'week' => $c[2], 'films' => [], 'tv' => []];
        $row = ['rank' => (int)$c[4], 'title' => $c[5], 'weeks' => (int)($c[7] ?? 0)];
        if ($c[3] === 'TV') { $row['season'] = $c[6] === 'N/A' ? null : $c[6]; $out[$iso]['tv'][] = $row; }
        else $out[$iso]['films'][] = $row;
    }
    fclose($in); @unlink($tmp);
    foreach ($out as &$o) {
        usort($o['films'], fn($a, $b) => $a['rank'] <=> $b['rank']);
        usort($o['tv'], fn($a, $b) => $a['rank'] <=> $b['rank']);
    }
    unset($o);
    $json = json_encode(['source' => 'Netflix Top 10 (netflix.com/tudum/top10)', 'updated' => gmdate('c'), 'countries' => $out],
        JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES);
    file_put_contents($cache . '.tmp', $json);
    rename($cache . '.tmp', $cache);
    return null;
}

function serve($cache) {
    $data = file_get_contents($cache);
    $country = strtoupper(preg_replace('/[^A-Za-z]/', '', $_GET['country'] ?? ''));
    if ($country === '') { echo $data; return; }
    $all = json_decode($data, true);
    $one = $all['countries'][$country] ?? null;
    if ($one === null) { http_response_code(404); echo json_encode(['error' => 'unknown country']); return; }
    echo json_encode(['source' => $all['source'], 'updated' => $all['updated'], 'country' => $country] + $one, JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES);
}

if (!is_file($cache)) {
    @set_time_limit(180);
    $err = refresh($cache);
    if ($err !== null) { http_response_code(502); echo json_encode(['error' => $err]); exit; }
    serve($cache);
    exit;
}
serve($cache);
if ((time() - filemtime($cache)) >= $maxAge) {
    // Eerst antwoorden (oude cijfers), daarna verversen
    if (function_exists('fastcgi_finish_request')) fastcgi_finish_request();
    @set_time_limit(180);
    refresh($cache);
}
