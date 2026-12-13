import { Injectable } from '@angular/core';
import { HttpClient, HttpHeaders, HttpParams } from '@angular/common/http';
import { BehaviorSubject, Observable, of, tap } from 'rxjs';
import { environment } from '../environments/environment.prod';

export interface LabContactInfo {
  phone: string;
  businessEmail: string;
  inCharge: string;
  timings: string;
}

export interface LabPackage {
  id: number;
  name: string;
  testCount: number;
  description: string;
  price: number;
  originalPrice?: number;
  fastingRequired: boolean;
  categoryTags?: string;
  detailsJson?: string;
}

export interface HomeBasicPkg {
  id?: number;
  name: string;
  testCount: number;
  discountPercentage?: number;
  parametersSummary: string;
  price: number;
  originalPrice?: number;
  fastingRequired: boolean;
}

@Injectable({
  providedIn: 'root'
})
export class LabService {
  private apiUrl = `${environment.apiUrl}/lab-packages`;
  private contactInfoSubject = new BehaviorSubject<LabContactInfo>({
    phone: '',
    businessEmail: '',
    inCharge: '',
    timings: ''
  });
  contactInfo$ = this.contactInfoSubject.asObservable();
  // private apiUrl = 'http://localhost:8080/api/lab-packages';
  private homeBasicApiUrl = `${environment.apiUrl}/home-basic-pkgs`;
  // private homeBasicApiUrl = 'http://localhost:8080/api/home-basic-pkgs';

  // In-Memory Cache
  private packagesCache: Map<string, LabPackage[]> = new Map<string, LabPackage[]>();

  constructor(private http: HttpClient) {}

  setCachedPackages(category: string, data: LabPackage[]): void {
    this.packagesCache.set(category || 'ALL', data);
  }

  getCachedPackages(category: string): LabPackage[] | undefined {
    return this.packagesCache.get(category || 'ALL');
  }

  getPackages(category?: string): Observable<LabPackage[]> {
    const key = category && category !== 'ALL' ? category : 'ALL';

    // If cache exists, return it immediately without API call
    if (this.packagesCache.has(key)) {
      return of(this.packagesCache.get(key)!);
    }

    let params = new HttpParams();
    if (category && category !== 'ALL') {
      params = params.set('category', category);
    }

    return this.http.get<LabPackage[]>(this.apiUrl, { params }).pipe(
      tap((data) => this.setCachedPackages(key, data || []))
    );
  }

  getHomeBasicPackages(): Observable<HomeBasicPkg[]> {
    return this.http.get<HomeBasicPkg[]>(this.homeBasicApiUrl);
  }

  getLabBookingHistory(mobile: string): Observable<any[]> {
    const cleanMobile = (mobile || localStorage.getItem('userMobile') || '').trim();
    const headers = new HttpHeaders({
      'X-Verified-Mobile': cleanMobile
    });
    return this.http.get<any[]>(`${this.apiUrl}/history`, { headers });
  }

  saveLabBooking(bookingData: any): Observable<any> {
    return this.http.post(`${this.apiUrl}/confirm-booking`, bookingData);
  }

 getContactInfo(): Observable<LabContactInfo> {
    return this.http.get<LabContactInfo>(`${this.apiUrl}/contact-info`).pipe(
      tap((info) => {
        if (info) {
          this.contactInfoSubject.next({
            phone: info.phone ?? this.contactInfoSubject.value.phone,
            businessEmail: info.businessEmail ?? this.contactInfoSubject.value.businessEmail,
            inCharge: info.inCharge ?? this.contactInfoSubject.value.inCharge,
            timings: info.timings ?? this.contactInfoSubject.value.timings
          });
        }
      })
    );
  }
}