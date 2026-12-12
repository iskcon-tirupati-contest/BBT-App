// pm2 process for the staging API. Start with:  pm2 start deploy/staging/ecosystem.staging.cjs && pm2 save
// Runs from the staging checkout (separate folder from production) and reads backend/.env there.
module.exports = {
  apps: [{
    name: 'bbt-api-staging',
    cwd: '/home/ubuntu/bbt-staging/backend',
    script: 'dist/main.js',
    node_args: '--env-file=.env',
    max_memory_restart: '400M',
    env: { NODE_ENV: 'production' },
  }],
};
