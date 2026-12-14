const fs = require('fs');
const path = require('path');

const legacy = path.join(__dirname, 'worldguard-legacy');
const sources = path.join(legacy, 'src', 'main', 'java');
const destination = path.join(legacy, 'src', 'main', 'resources', 'defaults', 'lang.yml');
const catalog = new Map();
const literal = /"(?:\\.|[^"\\])*"/.source;
const calls = new RegExp(
    '\\bMessages\\.(?:text|isCustomized)\\s*\\(\\s*(' + literal + ')\\s*,\\s*(' + literal + ')(?=\\s*[,)])', 'g');
const usageCalls = new RegExp(
    '\\bMessages\\.usage\\s*\\(\\s*(' + literal + ')\\s*,\\s*' + literal + '\\s*,\\s*(' + literal + ')(?=\\s*[,)])', 'g');
const movedCalls = new RegExp(
    '\\bMessages\\.textWithLegacyKey\\s*\\(\\s*(' + literal + ')\\s*,\\s*' + literal + '\\s*,\\s*(' + literal + ')(?=\\s*[,)])', 'g');
const loaderErrors = new RegExp(
    '\\btext\\s*\\(\\s*(' + literal + ')\\s*,\\s*(' + literal + ')(?=\\s*[,)])', 'g');
const pasteLinks = new RegExp('\\bpastebin\\([^,]+,[^,]+,[^,]+,\\s*(' + literal
    + ')\\s*,\\s*(' + literal + ')\\s*\\)', 'g');

function add(key, value) {
    if (catalog.has(key) && catalog.get(key) !== value) {
        throw new Error('Conflicting defaults for ' + key);
    }
    catalog.set(key, value);
}

function scan(directory) {
    for (const entry of fs.readdirSync(directory, { withFileTypes: true })) {
        const file = path.join(directory, entry.name);
        if (entry.isDirectory()) {
            scan(file);
        } else if (entry.name.endsWith('.java')) {
            const source = fs.readFileSync(file, 'utf8');
            const patterns = entry.name === 'Messages.java' ? [loaderErrors] : [calls, pasteLinks, movedCalls];
            for (const pattern of patterns) {
                for (const match of source.matchAll(pattern)) {
                    add(JSON.parse(match[1]), JSON.parse(match[2]));
                }
            }
            for (const match of source.matchAll(usageCalls)) {
                add('command-usage.' + JSON.parse(match[1]), JSON.parse(match[2]));
            }
            for (const annotation of source.matchAll(/@Command\(((?:"(?:\\.|[^"\\])*"|[^")])*)\)/g)) {
                const body = annotation[1];
                const alias = body.match(new RegExp('\\baliases\\s*=\\s*\\{\\s*(' + literal + ')'));
                if (!alias) {
                    continue;
                }
                const name = JSON.parse(alias[1]);
                const description = body.match(new RegExp('\\bdesc\\s*=\\s*(' + literal + ')'));
                if (description) {
                    add('help.' + name + '.description', JSON.parse(description[1]));
                }
                const usage = body.match(new RegExp('\\busage\\s*=\\s*(' + literal + ')'));
                add('command-usage.' + name, usage ? JSON.parse(usage[1]) : '');
            }
        }
    }
}

function sectionTree() {
    const root = new Map([
        ['Prefix', catalog.get('Prefix')], ['IncorrectUsage', catalog.get('IncorrectUsage')],
        ['command-usage', new Map()], ['region-info', new Map()]
    ]);
    for (const [key, value] of [...catalog.entries()].sort()) {
        if (key === 'Prefix' || key === 'IncorrectUsage') {
            continue;
        }
        const segments = key.split('.');
        const field = segments.pop();
        let section = root;
        for (const segment of segments) {
            if (!section.has(segment)) {
                section.set(segment, new Map());
            }
            section = section.get(segment);
            if (!(section instanceof Map)) {
                throw new Error('Message key is also a section in ' + key);
            }
        }
        if (section.has(field)) {
            throw new Error('Message key is also a section in ' + key);
        }
        section.set(field, value);
    }
    return root;
}

function render(section, indent) {
    const lines = [];
    for (const [field, value] of section) {
        const key = /^[a-z][a-z0-9-]*$/i.test(field) && !/^(?:y|n|yes|no|on|off|true|false|null)$/i.test(field)
            ? field : JSON.stringify(field);
        if (value instanceof Map) {
            lines.push(indent + key + ':', ...render(value, indent + '  '));
            if (!indent && (field === 'command-usage' || field === 'region-info')) {
                lines.push('');
            }
        } else {
            lines.push(indent + key + ': ' + JSON.stringify(value));
            if (!indent && field === 'IncorrectUsage') {
                lines.push('');
            }
        }
    }
    return lines;
}

scan(sources);
const header = [
    '# WorldGuard message templates. Save as UTF-8 and run /wg reload to apply edits.',
    '# Keep each message value quoted. Missing keys use the built-in text.',
    '# Use Minecraft & color codes. The numbers in %1%, %2%, etc. mark values supplied by WorldGuard.',
    '# Keep any named placeholders such as %what%, %name%, or %id% that you want to display.',
    '# A message explicitly set on a region takes precedence over the corresponding protection default.',
    '# Prefix adds a label and space to WorldGuard feedback. Command usage choices use angle brackets and commas.',
    '# Under command-usage, keys named after commands control the arguments shown after the command name.',
    '# The region-info section contains the /rg info report and its command feedback.',
    '# Use "" for no prefix.',
    '',
];
const yaml = [...header, ...render(sectionTree(), ''), ''].join('\n');
if (process.argv.includes('--check')) {
    if (yaml !== fs.readFileSync(destination, 'utf8')) {
        throw new Error('The packaged lang.yml is stale. Run node generate-lang.js.');
    }
} else {
    fs.writeFileSync(destination, yaml);
}
process.stdout.write(catalog.size + ' WorldGuard message defaults\n');
