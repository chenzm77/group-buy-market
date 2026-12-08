// 使用 Node 内置测试工具；只模拟 ES，不安装或启动实际集群。
import assert from 'node:assert/strict';
import { spawn, spawnSync } from 'node:child_process';
import { readFile } from 'node:fs/promises';
import http from 'node:http';
import path from 'node:path';
import test from 'node:test';
import { fileURLToPath } from 'node:url';

const root = fileURLToPath(new URL('../', import.meta.url));
const shell = process.env.ES_INIT_TEST_SHELL || (process.platform === 'win32'
    ? 'C:/Program Files/Git/usr/bin/sh.exe' : 'sh');
const resources = [
    ['/_ilm/policy/gbm-app-logs-retention', 'policies/application-log-retention.json'],
    ['/_index_template/gbm-spu-template', 'templates/spu-template.json'],
    ['/_index_template/gbm-app-logs-template', 'templates/application-log-template.json'],
    ['/spu_index', 'indices/spu-index.json'],
];
const json = async (file) => JSON.parse(await readFile(path.join(root, file), 'utf8'));

test('all initialization assets are JSON objects', async () => {
    for (const [, file] of resources) {
        const value = await json(file);
        assert.equal(typeof value, 'object', file);
        assert.ok(value !== null && !Array.isArray(value), file);
    }
});

test('SPU mapping matches every current SpuIndexDoc field and its Java type', async () => {
    const source = await readFile(path.join(root,
        '../../group-buy-market-search/group-buy-market-search-domain/src/main/java/',
        'com/github/chenzm77/search/domain/index/model/aggregate/SpuIndexDoc.java'), 'utf8');
    const fields = [...source.matchAll(/private\s+(Long|Integer|String|List<String>|List<PricePeriod>)\s+(\w+)\s*;/g)];
    const mapping = (await json('templates/spu-template.json')).template.mappings;
    assert.ok(fields.length > 0);
    assert.deepEqual(Object.keys(mapping.properties).sort(), fields.map((field) => field[2]).sort());
    for (const [, type, name] of fields) {
        const expected = type === 'Long' ? 'long' : type === 'Integer' ? 'integer'
            : type === 'List<PricePeriod>' ? 'nested' : name === 'mainImage' ? 'keyword' : 'text';
        assert.equal(mapping.properties[name].type, expected, name);
    }
    assert.deepEqual(mapping.properties.pricePeriods.properties, {
        startTime: { type: 'long' }, endTime: { type: 'long' },
        activityId: { type: 'long' }, price: { type: 'long' },
    });
    assert.equal(mapping.properties.spuName.analyzer, 'cjk');
    assert.equal(mapping.properties.tags.analyzer, 'cjk');
    assert.equal(mapping.dynamic, 'strict');
});

test('templates do not overlap and use single-node settings', async () => {
    const spu = await json('templates/spu-template.json');
    const logs = await json('templates/application-log-template.json');
    assert.deepEqual(spu.index_patterns, ['spu_index']);
    assert.deepEqual(logs.index_patterns, ['gbm-app-logs-*']);
    for (const template of [spu, logs]) {
        assert.equal(template.template.settings.number_of_shards, 1);
        assert.equal(template.template.settings.number_of_replicas, 0);
        assert.equal(template.data_stream, undefined);
    }
    assert.deepEqual(await json('indices/spu-index.json'), {});
});

test('shared logs bind a delete-only seven-day policy without touching SPU', async () => {
    const policy = await json('policies/application-log-retention.json');
    const logs = await json('templates/application-log-template.json');
    const spu = await json('templates/spu-template.json');
    assert.deepEqual(Object.keys(policy.policy.phases), ['delete']);
    assert.equal(policy.policy.phases.delete.min_age, '7d');
    assert.deepEqual(policy.policy.phases.delete.actions, { delete: {} });
    assert.equal(logs.template.settings['index.lifecycle.name'], 'gbm-app-logs-retention');
    assert.equal(spu.template.settings['index.lifecycle.name'], undefined);
    assert.equal(logs.template.mappings.dynamic, false);
    assert.equal(logs.template.mappings.properties['@timestamp'].type, 'date');
    for (const [field, type] of Object.entries({
        traceId: 'keyword', spanId: 'keyword', event: 'keyword', httpMethod: 'keyword',
        path: 'keyword', status: 'integer', durationMs: 'double', responseBytes: 'long', errorType: 'keyword',
    })) {
        assert.equal(logs.template.mappings.properties[field].type, type, field);
    }
});

test('shell script is LF-only and does not contain destructive or cluster-setting APIs', async () => {
    const script = await readFile(path.join(root, 'init-elasticsearch.sh'), 'utf8');
    assert.ok(!script.includes('\r'));
    assert.ok(!script.includes('request DELETE'));
    assert.ok(!script.includes('/_cluster/settings'));
    assert.ok(!script.includes('--insecure'));
});

const prerequisite = spawnSync(shell, ['-c', 'command -v curl && command -v jq'], { encoding: 'utf8' });
const integrationOptions = prerequisite.status === 0 ? {} : {
    skip: 'requires an executable POSIX sh plus curl and jq on PATH',
};

async function withEs(options, action) {
    const requests = [];
    const stored = new Set(options.existing || []);
    let healthChecks = 0;
    const server = http.createServer(async (request, response) => {
        let body = '';
        for await (const chunk of request) body += chunk;
        const pathname = new URL(request.url, 'http://localhost').pathname;
        requests.push({ method: request.method, pathname, body, authorization: request.headers.authorization });
        const reply = (status, value) => {
            response.writeHead(status, { 'Content-Type': 'application/json' });
            response.end(JSON.stringify(value));
        };
        if (pathname === '/_cluster/health') {
            healthChecks++;
            if (options.disconnectFirstHealth && healthChecks === 1) {
                request.socket.destroy();
                return;
            }
            if (options.healthStatus) return reply(options.healthStatus, {});
            const red = options.alwaysRed || (options.redFirstHealth && healthChecks === 1);
            return reply(200, { status: red ? 'red' : 'yellow', timed_out: Boolean(red) });
        }
        if (request.method === 'GET') {
            if (options.lookupStatus) return reply(options.lookupStatus, {});
            return reply(stored.has(pathname) ? 200 : 404, {});
        }
        if (request.method === 'PUT') {
            if (options.putStatus) return reply(options.putStatus, {});
            stored.add(pathname);
            if (options.disconnectPutOnce && !options.disconnected) {
                options.disconnected = true;
                request.socket.destroy();
                return;
            }
            return reply(200, { acknowledged: options.acknowledged !== false });
        }
        reply(405, {});
    });
    await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
    const run = (extraEnv = {}) => new Promise((resolve, reject) => {
        const child = spawn(shell, ['./init-elasticsearch.sh'], {
            cwd: root,
            env: {
                ...process.env,
                ES_URL: `http://127.0.0.1:${server.address().port}/`,
                ES_USERNAME: '', ES_PASSWORD: '', ES_CA_CERT: '',
                ES_WAIT_ATTEMPTS: '2', ES_WAIT_INTERVAL_SECONDS: '1',
                ES_CONNECT_TIMEOUT_SECONDS: '1', ES_REQUEST_TIMEOUT_SECONDS: '3',
                // 测试只访问本机，不经过宿主机代理。
                NO_PROXY: '127.0.0.1,localhost', no_proxy: '127.0.0.1,localhost',
                ...extraEnv,
            },
        });
        let output = '';
        const timer = setTimeout(() => child.kill(), 15000);
        child.stdout.on('data', (chunk) => { output += chunk; });
        child.stderr.on('data', (chunk) => { output += chunk; });
        child.on('error', (error) => { clearTimeout(timer); reject(error); });
        child.on('close', (code) => { clearTimeout(timer); resolve({ code, output }); });
    });
    try {
        await action({ run, requests });
    } finally {
        server.closeAllConnections();
        await new Promise((resolve) => server.close(resolve));
    }
}

test('fresh initialization creates exactly four resources in dependency order; rerun writes nothing', integrationOptions, async () => {
    await withEs({}, async ({ run, requests }) => {
        const result = await run();
        assert.equal(result.code, 0, result.output);
        const puts = requests.filter((request) => request.method === 'PUT');
        assert.deepEqual(puts.map((request) => request.pathname), resources.map(([pathname]) => pathname));
        for (const [index, request] of puts.entries()) {
            assert.deepEqual(JSON.parse(request.body), await json(resources[index][1]));
        }
        requests.length = 0;
        const rerun = await run();
        assert.equal(rerun.code, 0, rerun.output);
        assert.equal(requests.filter((request) => request.method === 'PUT').length, 0);
    });
});

for (const options of [{ redFirstHealth: true }, { disconnectFirstHealth: true }]) {
    test(`readiness retries temporary failure: ${JSON.stringify(options)}`, integrationOptions, async () => {
        await withEs(options, async ({ run, requests }) => {
            const result = await run();
            assert.equal(result.code, 0, result.output);
            assert.equal(requests.filter((request) => request.pathname === '/_cluster/health').length, 2);
        });
    });
}

for (const options of [
    { healthStatus: 401 }, { healthStatus: 403 }, { alwaysRed: true },
    { lookupStatus: 403 }, { lookupStatus: 500 }, { putStatus: 400 }, { acknowledged: false },
]) {
    test(`HTTP or readiness failure exits nonzero: ${JSON.stringify(options)}`, integrationOptions, async () => {
        await withEs(options, async ({ run, requests }) => {
            const result = await run();
            assert.notEqual(result.code, 0, result.output);
            assert.ok(!result.output.includes('completed;'), result.output);
            assert.equal(requests.filter((request) => request.method === 'PUT').length,
                options.putStatus || options.acknowledged === false ? 1 : 0);
        });
    });
}

test('lost create response can be recovered by rerunning without rewriting existing resources', integrationOptions, async () => {
    await withEs({ disconnectPutOnce: true }, async ({ run, requests }) => {
        assert.notEqual((await run()).code, 0);
        requests.length = 0;
        const result = await run();
        assert.equal(result.code, 0, result.output);
        assert.equal(requests.filter((request) => request.method === 'PUT').length, 3);
    });
});

test('credentials reach ES but are not printed', integrationOptions, async () => {
    await withEs({}, async ({ run, requests }) => {
        const result = await run({ ES_USERNAME: 'init-user', ES_PASSWORD: 'private-test-password' });
        assert.equal(result.code, 0, result.output);
        const authorization = `Basic ${Buffer.from('init-user:private-test-password').toString('base64')}`;
        assert.ok(requests.every((request) => request.authorization === authorization));
        assert.ok(!result.output.includes('private-test-password'));
    });
});

test('invalid local environment fails before contacting ES', integrationOptions, async () => {
    await withEs({}, async ({ run, requests }) => {
        for (const env of [{ ES_PASSWORD: 'only-password' }, { ES_WAIT_ATTEMPTS: '0' }, { ES_WAIT_ATTEMPTS: '-1' }]) {
            assert.notEqual((await run(env)).code, 0);
        }
        assert.equal(requests.length, 0);
    });
});
