import 'reflect-metadata';
import { Body, Controller, Get, Post, Headers, Module, HttpException, BadRequestException, UnauthorizedException, ForbiddenException, ConflictException, ServiceUnavailableException, Query, Param, NotFoundException } from '@nestjs/common';
import { NestFactory } from '@nestjs/core';
import { Pool, PoolClient } from 'pg';
import { randomBytes, scryptSync, timingSafeEqual, createHash, randomUUID } from 'node:crypto';
import { CoreApi } from './core-api';
import { SellingApi } from './selling';
import { ImportsApi } from './imports';
import { AfterSalesApi } from './aftersales';
import { InventoryApi } from './inventory';
import { RestockApi } from './restock';
import { SalesApi } from './sales';
import { CheckoutApi, razorpayMode } from './checkout';
import { OnboardingApi } from './onboarding';
import { PoliciesApi } from './policies';
import { LoginOtpApi } from './login-otp';
import { StaffSelfApi } from './staff-self';
import { StaffRegistrationApi } from './staff-registration';
import { StaffInsightsApi } from './staff-insights';
import { AttendanceApi, startAttendanceSweeper } from './attendance';
import { PayrollApi, startPayrollScheduler } from './payroll';
import { ClientErrorsApi } from './client-errors';
import { BooksApi } from './books';
import { ShopApi } from './shop';
import { PurchasingApi } from './purchasing';
import { ExtensionsApi } from './extensions';
import { ReportsApi } from './reports';
import { StallQrApi } from './stall-qr';
import { QuickSellApi } from './quick-sell';
import { NotificationsApi, startNotifier } from './notifications';
import { pool, hash, uuid, str, qty, day, password, verify, auth, admin, access, assertLocationAccess, tx, operation, location, move, money, lockedShift, equalCredit, num } from './core';
import type { Actor } from './core';
// Route order matters: OnboardingApi (barcodes/coverage) must come before CheckoutApi (barcodes/:code).
@Module({controllers:[CoreApi,StallQrApi,QuickSellApi,SellingApi,ImportsApi,InventoryApi,RestockApi,SalesApi,AfterSalesApi,OnboardingApi,CheckoutApi,PoliciesApi,LoginOtpApi,StaffSelfApi,StaffRegistrationApi,StaffInsightsApi,AttendanceApi,PayrollApi,ClientErrorsApi,BooksApi,ShopApi,PurchasingApi,ExtensionsApi,ReportsApi,NotificationsApi]}) class AppModule{}
const loginLimits=new Map<string,{count:number,until:number}>();
const LOGIN_LIMIT_MAX_KEYS=5000;
function clientIp(req:any):string{
  const remote=String(req.socket?.remoteAddress||'');
  const trusted=remote==='127.0.0.1'||remote==='::1'||remote==='::ffff:127.0.0.1';
  if(trusted){
    const xf=String(req.headers['x-real-ip']||'').trim()||String(req.headers['x-forwarded-for']||'').split(',')[0].trim();
    if(xf&&/^[0-9a-fA-F:.]+$/.test(xf))return xf;
  }
  return remote||'unknown';
}
function touchLoginLimit(key:string,now:number){
  for(const [k,v] of loginLimits)if(v.until<=now)loginLimits.delete(k);
  if(loginLimits.size>=LOGIN_LIMIT_MAX_KEYS){
    const oldest=[...loginLimits.entries()].sort((a,b)=>a[1].until-b[1].until).slice(0,Math.ceil(LOGIN_LIMIT_MAX_KEYS/10));
    for(const [k] of oldest)loginLimits.delete(k);
  }
  const entry=loginLimits.get(key);
  const state=entry&&entry.until>now?entry:{count:0,until:now+60000};
  state.count++;
  loginLimits.set(key,state);
  return state;
}
async function bootstrap(){if(!process.env.DATABASE_URL)throw new Error('DATABASE_URL required');const app=await NestFactory.create(AppModule,{rawBody:true});(app as any).useBodyParser('json',{limit:'3mb'});app.use((req:any,res:any,next:any)=>{if(['/auth/login','/auth/otp/send','/auth/otp/verify'].includes(req.path)&&req.method==='POST'&&process.env.BBT_TEST!=='1'){const now=Date.now();const state=touchLoginLimit(clientIp(req),now);if(state.count>30){res.status(429).json({message:'Too many login attempts; retry in one minute'});return;}}next();});
  // The registration page is public: 40 requests a minute per address, counted apart from logins.
  app.use('/registration',(req:any,res:any,next:any)=>{if(process.env.BBT_TEST!=='1'&&touchLoginLimit('reg:'+clientIp(req),Date.now()).count>40){res.status(429).json({message:'Too many tries. Please wait one minute'});return;}next();});
  app.enableShutdownHooks();await app.listen(Number(process.env.PORT||4000),'127.0.0.1');startAttendanceSweeper();startPayrollScheduler();startNotifier();
  // Go-live guard: say loudly which payment mode the server is in, and why if Razorpay is off.
  const mode=razorpayMode(),key=process.env.RAZORPAY_KEY_ID||'';
  if(mode==='off'&&key.startsWith('rzp_test_'))console.warn('[payments] Razorpay OFF: test keys on a production server. Set live keys, or RAZORPAY_ALLOW_TEST=true for a trial.');
  else console.log(`[payments] Razorpay mode: ${mode}`);
  if(process.env.NODE_ENV==='production'&&mode==='live'&&!process.env.RAZORPAY_WEBHOOK_SECRET)console.warn('[payments] RAZORPAY_WEBHOOK_SECRET missing: payments confirm only by polling.');}
bootstrap().catch(e=>{console.error(e.message);process.exit(1);});
