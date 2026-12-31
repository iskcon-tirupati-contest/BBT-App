// Helpers for employee joining-form fields stored on staff_profiles.
import { BadRequestException } from '@nestjs/common';
import type { PoolClient } from 'pg';
import { str } from './core';

export const STAFF_PROFILE_COLS = `
  p.full_name, p.marital_status, p.dependents_count, p.present_address, p.date_of_birth::text AS date_of_birth,
  p.mobile, p.alt_mobile, p.blood_group, p.two_wheeler, p.has_passport_photo,
  p.qualification, p.year_of_passing, p.university, p.grade, p.percentage, p.specialization,
  p.previous_company, p.previous_designation, p.work_experience, p.date_of_resign::text AS date_of_resign,
  p.references_json, p.doc_resume, p.doc_bank_passbook, p.doc_aadhar, p.doc_reference_aadhar,
  p.date_of_joining::text AS date_of_joining, p.verified_at`;

function optText(v: any, max = 500): string | null {
  if (v === undefined || v === null || v === '') return null;
  return str(v, max);
}

function optDate(v: any): string | null {
  if (v === undefined || v === null || v === '') return null;
  const s = String(v).slice(0, 10);
  if (!/^\d{4}-\d{2}-\d{2}$/.test(s)) throw new BadRequestException('Invalid date (use YYYY-MM-DD)');
  return s;
}

function optInt(v: any, min: number, max: number): number | null {
  if (v === undefined || v === null || v === '') return null;
  const n = Number(v);
  if (!Number.isInteger(n) || n < min || n > max) throw new BadRequestException('Invalid number');
  return n;
}

function optBool(v: any): boolean | null {
  if (v === undefined || v === null || v === '') return null;
  if (typeof v === 'boolean') return v;
  if (v === 'true' || v === true || v === 1 || v === '1') return true;
  if (v === 'false' || v === false || v === 0 || v === '0') return false;
  throw new BadRequestException('Invalid boolean');
}

function optPct(v: any): number | null {
  if (v === undefined || v === null || v === '') return null;
  const n = Number(v);
  if (!Number.isFinite(n) || n < 0 || n > 100) throw new BadRequestException('Invalid percentage');
  return Math.round(n * 100) / 100;
}

function parseReferences(v: any): any[] {
  if (v === undefined || v === null || v === '') return [];
  if (!Array.isArray(v)) throw new BadRequestException('references must be an array');
  if (v.length > 3) throw new BadRequestException('At most 3 references');
  return v.map((r: any) => ({
    name: optText(r?.name, 120) || '',
    relation: optText(r?.relation, 80) || '',
    mobile: optText(r?.mobile, 20) || '',
    profession: optText(r?.profession, 120) || '',
    address: optText(r?.address, 500) || '',
  })).filter((r: any) => Object.values(r).some(Boolean));
}

/** Parse joining-form fields from a create/update body (all optional). */
export function parseStaffProfile(b: any) {
  return {
    fullName: optText(b.fullName ?? b.displayName, 120),
    maritalStatus: optText(b.maritalStatus, 40),
    dependentsCount: optInt(b.dependentsCount, 0, 50),
    presentAddress: optText(b.presentAddress, 1000),
    dateOfBirth: optDate(b.dateOfBirth),
    mobile: optText(b.mobile, 20),
    altMobile: optText(b.altMobile, 20),
    bloodGroup: optText(b.bloodGroup, 30),
    twoWheeler: optBool(b.twoWheeler),
    hasPassportPhoto: optBool(b.hasPassportPhoto),
    qualification: optText(b.qualification, 120),
    yearOfPassing: optInt(b.yearOfPassing, 1950, 2100),
    university: optText(b.university, 200),
    grade: optText(b.grade, 40),
    percentage: optPct(b.percentage),
    specialization: optText(b.specialization, 120),
    previousCompany: optText(b.previousCompany, 200),
    previousDesignation: optText(b.previousDesignation, 120),
    workExperience: optText(b.workExperience, 200),
    dateOfResign: optDate(b.dateOfResign),
    references: parseReferences(b.references),
    docResume: optBool(b.docResume),
    docBankPassbook: optBool(b.docBankPassbook),
    docAadhar: optBool(b.docAadhar),
    docReferenceAadhar: optBool(b.docReferenceAadhar),
    dateOfJoining: optDate(b.dateOfJoining),
  };
}

export type StaffProfile = ReturnType<typeof parseStaffProfile>;

/** Paper ticks (photo, resume ...) that are not sent keep their value: uploading a document sets them. */
export async function upsertStaffProfile(c: PoolClient, staffId: string, p: StaffProfile) {
  await c.query(
    `INSERT INTO staff_profiles(
      staff_id, full_name, marital_status, dependents_count, present_address, date_of_birth,
      mobile, alt_mobile, blood_group, two_wheeler, has_passport_photo,
      qualification, year_of_passing, university, grade, percentage, specialization,
      previous_company, previous_designation, work_experience, date_of_resign,
      references_json, doc_resume, doc_bank_passbook, doc_aadhar, doc_reference_aadhar, date_of_joining, updated_at
    ) VALUES (
      $1,$2,$3,$4,$5,$6,$7,$8,$9,$10,coalesce($11::boolean,false),$12,$13,$14,$15,$16,$17,$18,$19,$20,$21,$22::jsonb,coalesce($23::boolean,false),coalesce($24::boolean,false),coalesce($25::boolean,false),coalesce($26::boolean,false),$27,now()
    )
    ON CONFLICT (staff_id) DO UPDATE SET
      full_name=EXCLUDED.full_name, marital_status=EXCLUDED.marital_status, dependents_count=EXCLUDED.dependents_count,
      present_address=EXCLUDED.present_address, date_of_birth=EXCLUDED.date_of_birth, mobile=EXCLUDED.mobile,
      alt_mobile=EXCLUDED.alt_mobile, blood_group=EXCLUDED.blood_group, two_wheeler=EXCLUDED.two_wheeler,
      has_passport_photo=coalesce($11::boolean,staff_profiles.has_passport_photo), qualification=EXCLUDED.qualification,
      year_of_passing=EXCLUDED.year_of_passing, university=EXCLUDED.university, grade=EXCLUDED.grade,
      percentage=EXCLUDED.percentage, specialization=EXCLUDED.specialization, previous_company=EXCLUDED.previous_company,
      previous_designation=EXCLUDED.previous_designation, work_experience=EXCLUDED.work_experience,
      date_of_resign=EXCLUDED.date_of_resign, references_json=EXCLUDED.references_json,
      doc_resume=coalesce($23::boolean,staff_profiles.doc_resume), doc_bank_passbook=coalesce($24::boolean,staff_profiles.doc_bank_passbook), doc_aadhar=coalesce($25::boolean,staff_profiles.doc_aadhar),
      doc_reference_aadhar=coalesce($26::boolean,staff_profiles.doc_reference_aadhar), date_of_joining=EXCLUDED.date_of_joining, updated_at=now()`,
    [
      staffId, p.fullName, p.maritalStatus, p.dependentsCount, p.presentAddress, p.dateOfBirth,
      p.mobile, p.altMobile, p.bloodGroup, p.twoWheeler, p.hasPassportPhoto,
      p.qualification, p.yearOfPassing, p.university, p.grade, p.percentage, p.specialization,
      p.previousCompany, p.previousDesignation, p.workExperience, p.dateOfResign,
      JSON.stringify(p.references), p.docResume, p.docBankPassbook, p.docAadhar, p.docReferenceAadhar, p.dateOfJoining,
    ],
  );
}

/** Map a joined staff+profile row. Snake_case keys match existing Android clients. */
export function mapStaffRow(r: any) {
  let refs = r.references_json;
  if (typeof refs === 'string') {
    try { refs = JSON.parse(refs || '[]'); } catch { refs = []; }
  }
  if (!Array.isArray(refs)) refs = [];
  return {
    id: r.id,
    username: r.username,
    display_name: r.display_name,
    employee_code: r.employee_code,
    role: r.role,
    active: r.active,
    full_access: r.full_access === true,
    incentive_rate_bps: r.incentive_rate_bps ?? null,
    location_ids: r.location_ids || [],
    location_names: r.location_names || [],
    full_name: r.full_name || r.display_name || '',
    marital_status: r.marital_status || '',
    dependents_count: r.dependents_count,
    present_address: r.present_address || '',
    date_of_birth: r.date_of_birth ? String(r.date_of_birth).slice(0, 10) : '',
    mobile: r.mobile || '',
    alt_mobile: r.alt_mobile || '',
    blood_group: r.blood_group || '',
    two_wheeler: r.two_wheeler,
    has_passport_photo: !!r.has_passport_photo,
    qualification: r.qualification || '',
    year_of_passing: r.year_of_passing,
    university: r.university || '',
    grade: r.grade || '',
    percentage: r.percentage != null ? Number(r.percentage) : null,
    specialization: r.specialization || '',
    previous_company: r.previous_company || '',
    previous_designation: r.previous_designation || '',
    work_experience: r.work_experience || '',
    date_of_resign: r.date_of_resign ? String(r.date_of_resign).slice(0, 10) : '',
    references: refs,
    doc_resume: !!r.doc_resume,
    doc_bank_passbook: !!r.doc_bank_passbook,
    doc_aadhar: !!r.doc_aadhar,
    doc_reference_aadhar: !!r.doc_reference_aadhar,
    verified: !!r.verified_at,
    photo_id: r.photo_id ?? null,
    date_of_joining: r.date_of_joining ? String(r.date_of_joining).slice(0, 10) : '',
  };
}

/** The same fields as [mapStaffRow], from a parsed profile that has no account yet. */
export function profileRow(p: StaffProfile) {
  return mapStaffRow({
    full_name: p.fullName, marital_status: p.maritalStatus, dependents_count: p.dependentsCount, present_address: p.presentAddress, date_of_birth: p.dateOfBirth,
    mobile: p.mobile, alt_mobile: p.altMobile, blood_group: p.bloodGroup, two_wheeler: p.twoWheeler, qualification: p.qualification, year_of_passing: p.yearOfPassing,
    university: p.university, grade: p.grade, percentage: p.percentage, specialization: p.specialization, previous_company: p.previousCompany,
    previous_designation: p.previousDesignation, work_experience: p.workExperience, date_of_resign: p.dateOfResign, references_json: p.references,
  });
}
