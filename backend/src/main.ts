import 'reflect-metadata';
import { Controller, Get, Module, ServiceUnavailableException } from '@nestjs/common';
import { NestFactory } from '@nestjs/core';
import { Pool } from 'pg';
const pool = new Pool({connectionString: process.env.DATABASE_URL, connectionTimeoutMillis: 3000});
@Controller()
class HealthController {
 @Get('health') async health() {
  try { await pool.query('SELECT 1'); return {status:'ok',database:'ok'}; }
  catch { throw new ServiceUnavailableException('Database unavailable'); }
 }
}
@Module({controllers:[HealthController]})
class AppModule {}
async function bootstrap() {
 if (!process.env.DATABASE_URL) throw new Error('DATABASE_URL required');
 const app = await NestFactory.create(AppModule);
 app.enableShutdownHooks();
 await app.listen(Number(process.env.PORT || 4000), '127.0.0.1');
}
bootstrap().catch(e=>{console.error(e.message);process.exit(1);});
