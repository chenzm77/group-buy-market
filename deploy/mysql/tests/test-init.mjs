// 仅检查资产和模拟 mysql 客户端；不启动/连接 MySQL，也不实际执行任何 SQL。
import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { readFileSync, existsSync } from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import test from 'node:test';

const root = fileURLToPath(new URL('../../../', import.meta.url));
const script = path.join(root, 'deploy/mysql/init-mysql.sh');
const services = ['user', 'goods', 'inventory', 'groupbuy', 'marketing', 'order', 'payment', 'fulfillment', 'refund', 'media'];
const bash = process.env.MYSQL_INIT_TEST_BASH || (process.platform === 'win32' ? 'C:/Program Files/Git/bin/bash.exe' : 'bash');
const shellAvailable = spawnSync(bash, ['--version'], { encoding:'utf8' }).status === 0;
const shellOptions = shellAvailable ? {} : { skip:'requires Bash 4+; no MySQL installation is needed' };

// 用导出的 Bash 函数覆盖 mysql 命令。记录建库和所选库，读取 SQL 但绝不执行它。
const mockClient = `
mysql() {
    local argument database='' query=''
    for argument in "$@"; do
        case "$argument" in
            --database=*) database="\${argument#--database=}" ;;
            --execute=*) query="\${argument#--execute=}" ;;
            --defaults-extra-file=*) [[ -r "\${argument#--defaults-extra-file=}" ]] || return 99 ;;
        esac
    done
    if [[ "$query" == 'SELECT 1' ]]; then
        [[ "\${MOCK_FAIL_READY:-}" != true ]]
        return
    fi
    if [[ -n "$query" ]]; then printf 'MOCK_CREATE %s\\n' "$query"; return 0; fi
    printf 'MOCK_SCHEMA %s\\n' "$database"
    local line count=0
    while IFS= read -r line || [[ -n "$line" ]]; do count=$((count+1)); done
    (( count > 0 )) || return 98
    [[ "$database" != "\${MOCK_FAIL_DATABASE:-}" ]]
}
export -f mysql
exec bash "$1"
`;

function run(overrides = {}) {
    const environment = { ...process.env, MYSQL_INIT_PASSWORD:'TEST_CREDENTIAL_DO_NOT_PRINT', MYSQL_WAIT_ATTEMPTS:'1', MYSQL_WAIT_INTERVAL_SECONDS:'1' };
    delete environment.MYSQL_INIT_DEFAULTS_FILE;
    for (const service of services) environment[`${service.toUpperCase()}_DB_NAME`] = `group_buy_market_${service}`;
    return spawnSync(bash, ['-c', mockClient, 'mysql-init-test', script.replaceAll('\\', '/')], {
        env:{ ...environment, ...overrides }, encoding:'utf8', timeout:15000,
    });
}

test('ten independent database defaults match Nacos and every original SQL file exists', () => {
    const source = readFileSync(script, 'utf8');
    const databaseNames = new Set();
    const registrations = [...source.matchAll(/^register_service (\w+) "\$\{(\w+)-([^}]+)\}" (.+)$/gm)];
    assert.equal(registrations.length, 10);
    assert.deepEqual(registrations.map(row => row[1]), services);
    for (const [, service, variable, database, sql] of registrations) {
        assert.equal(variable, `${service.toUpperCase()}_DB_NAME`);
        assert.equal(database, `group_buy_market_${service}`);
        assert.ok(!databaseNames.has(database));
        databaseNames.add(database);
        const nacos = readFileSync(path.join(root, `deploy/nacos/configs/services/group-buy-market-${service}.yaml`), 'utf8');
        assert.ok(nacos.includes('${'+variable+':'+database+'}'), service);
        assert.ok(existsSync(path.join(root, sql)), sql);
        assert.match(readFileSync(path.join(root, sql), 'utf8'), /CREATE TABLE/i);
    }
    assert.ok(!source.includes('register_service auth '));
    assert.ok(!source.includes('register_service search '));
    assert.ok(!source.includes('DROP DATABASE'));
    const commands = source.split('\n').filter(line => !line.trimStart().startsWith('#')).join('\n');
    assert.ok(!commands.includes('--force'));
    assert.ok(!source.includes('\r'));
});

test('Bash syntax is valid', shellOptions, () => {
    const result = spawnSync(bash, ['-n', script.replaceAll('\\', '/')], { encoding:'utf8' });
    assert.equal(result.status, 0, result.stderr);
});

test('initializes exactly ten databases, with no credentials in output', shellOptions, () => {
    const result = run();
    assert.equal(result.status, 0, result.stderr);
    const actual = [...result.stdout.matchAll(/^MOCK_SCHEMA (.+)$/gm)].map(row => row[1].trim());
    assert.deepEqual(actual, services.map(service => `group_buy_market_${service}`));
    assert.equal([...result.stdout.matchAll(/^MOCK_CREATE /gm)].length, 10);
    assert.ok(!(result.stdout+result.stderr).includes('TEST_CREDENTIAL_DO_NOT_PRINT'));
});

test('database override selects the same database for CREATE and schema import', shellOptions, () => {
    const result = run({ USER_DB_NAME:'demo_user' });
    assert.equal(result.status, 0, result.stderr);
    assert.ok(result.stdout.includes('CREATE DATABASE IF NOT EXISTS `demo_user`'));
    assert.match(result.stdout, /^MOCK_SCHEMA demo_user$/m);
});

for (const [name, overrides] of Object.entries({
    'duplicate database':{ GOODS_DB_NAME:'group_buy_market_user' },
    'unsafe database identifier':{ USER_DB_NAME:'db`; DROP DATABASE test;' },
    'empty database':{ USER_DB_NAME:'' },
})) {
    test(`rejects ${name} before calling mysql`, shellOptions, () => {
        const result = run(overrides);
        assert.notEqual(result.status, 0);
        assert.ok(!result.stdout.includes('MOCK_'));
    });
}

test('connection or authentication failure does not create databases', shellOptions, () => {
    const result = run({ MOCK_FAIL_READY:'true' });
    assert.notEqual(result.status, 0);
    assert.ok(!result.stdout.includes('MOCK_CREATE'));
});

test('SQL failure stops immediately and does not proceed to the next service', shellOptions, () => {
    const result = run({ MOCK_FAIL_DATABASE:'group_buy_market_goods' });
    assert.notEqual(result.status, 0);
    assert.match(result.stdout, /^MOCK_SCHEMA group_buy_market_user$/m);
    assert.match(result.stdout, /^MOCK_SCHEMA group_buy_market_goods$/m);
    assert.ok(!result.stdout.includes('MOCK_SCHEMA group_buy_market_inventory'));
});
