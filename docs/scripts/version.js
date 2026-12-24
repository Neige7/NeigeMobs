const fs = require('node:fs');
const path = require('node:path');
const properties = fs.readFileSync(path.resolve(__dirname, '../../gradle.properties'), 'utf8');
exports.version = properties.match(/^version=(\S+)/m)[1];
