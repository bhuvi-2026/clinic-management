import { Component, Output, EventEmitter, OnDestroy } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { AuthService } from '../auth.service';

@Component({
  selector: 'app-login',
  standalone: true,
  imports: [CommonModule, FormsModule],
  templateUrl: './login.component.html',
  styleUrl: './login.component.css'
})
export class LoginComponent implements OnDestroy {
  @Output() loginSuccess = new EventEmitter<{ name: string, email: string }>();
  @Output() closeLogin = new EventEmitter<void>();

  username: string = '';
  mobileNumber: string = '';
  otp: string = '';
  isOtpSent: boolean = false;
  isLoading: boolean = false;
  errorMessage: string = '';

  // 2-Minute (120 seconds) Timer State
  countdown: number = 120;
  isOtpExpired: boolean = false;
  private timerInterval: any = null;

  constructor(private authService: AuthService) {}

  ngOnDestroy(): void {
    this.clearTimer();
  }

  private clearTimer(): void {
    if (this.timerInterval) {
      clearInterval(this.timerInterval);
      this.timerInterval = null;
    }
  }

  startTwoMinuteTimer(): void {
    this.clearTimer();
    this.countdown = 120;
    this.isOtpExpired = false;

    this.timerInterval = setInterval(() => {
      if (this.countdown > 0) {
        this.countdown--;
      } else {
        this.isOtpExpired = true;
        this.clearTimer();
      }
    }, 1000);
  }

  // Formats seconds into MM:SS (e.g., 01:59)
  get formattedTimer(): string {
    const minutes = Math.floor(this.countdown / 60);
    const seconds = this.countdown % 60;
    const minStr = minutes < 10 ? '0' + minutes : '' + minutes;
    const secStr = seconds < 10 ? '0' + seconds : '' + seconds;
    return `${minStr}:${secStr}`;
  }

  isRequestOtpValid(): boolean {
    return !this.isLoading &&
           !!this.username &&
           this.username.trim().length > 0 &&
           !!this.mobileNumber &&
           this.mobileNumber.trim().length === 10;
  }

  isVerifyOtpValid(): boolean {
    return !this.isLoading &&
           !this.isOtpExpired &&
           !!this.otp &&
           this.otp.trim().length === 6;
  }

  onRequestOtp(): void {
    if (!this.isRequestOtpValid()) {
      this.errorMessage = 'Please enter your name and a valid 10-digit mobile number';
      return;
    }

    this.isLoading = true;
    this.errorMessage = '';

    this.authService.requestOtp(this.mobileNumber.trim()).subscribe({
      next: () => {
        this.isOtpSent = true;
        this.isLoading = false;
        this.otp = '';
        this.startTwoMinuteTimer();
      },
      error: (err: any) => {
        this.errorMessage = err.error?.message || err.message || 'Failed to send OTP to WhatsApp. Please try again.';
        this.isLoading = false;
      }
    });
  }

  onResendOtp(): void {
    if (this.isLoading || this.countdown > 0) {
      return;
    }

    this.isLoading = true;
    this.errorMessage = '';
    this.otp = '';

    this.authService.requestOtp(this.mobileNumber.trim()).subscribe({
      next: () => {
        this.isLoading = false;
        this.startTwoMinuteTimer();
      },
      error: (err: any) => {
        this.errorMessage = err.error?.message || err.message || 'Could not resend OTP. Please try again.';
        this.isLoading = false;
      }
    });
  }

  onChangeNumber(): void {
    this.clearTimer();
    this.isOtpSent = false;
    this.isOtpExpired = false;
    this.otp = '';
    this.errorMessage = '';
  }

  onVerifyOtp(): void {
    if (this.isOtpExpired) {
      this.errorMessage = 'OTP has expired. Please click Resend OTP.';
      return;
    }

    if (!this.isVerifyOtpValid()) {
      this.errorMessage = 'Please enter the 6-digit OTP received on WhatsApp';
      return;
    }

    this.isLoading = true;
    this.errorMessage = '';

    this.authService.verifyOtp(this.mobileNumber.trim(), this.otp.trim()).subscribe({
      next: (res: any) => {
        if (res.success) {
          this.clearTimer();
          const patientName = this.username.trim() || 'User';
          const patientEmail = res.userEmail || '';

          const sessionPayload = {
            name: patientName,
            mobile: this.mobileNumber.trim(),
            email: patientEmail,
            loginTime: new Date().getTime()
          };
          localStorage.setItem('user_session', JSON.stringify(sessionPayload));
          localStorage.setItem('userMobile', this.mobileNumber.trim());
          localStorage.setItem('userName', patientName);

          this.loginSuccess.emit({
            name: patientName,
            email: patientEmail
          });
        }
        this.isLoading = false;
      },
      error: (err: any) => {
        this.errorMessage = err.error?.message || err.message || 'Invalid OTP entered. Please check your WhatsApp.';
        this.otp = '';
        this.isLoading = false;
      }
    });
  }

  blockNumbers(event: any): void {
    const pattern = /[a-zA-Z ]/;
    const inputChar = String.fromCharCode(event.charCode || event.which);
    if (!pattern.test(inputChar)) {
      event.preventDefault();
    }
  }

  blockAlphabets(event: KeyboardEvent): void {
    if (event.key === 'Enter') {
      this.onRequestOtp();
      return;
    }
    const pattern = /[0-9]/;
    if (!pattern.test(event.key) && event.key.length === 1) {
      event.preventDefault();
    }
  }

  onOtpKeyDown(event: KeyboardEvent): void {
    if (event.key === 'Enter') {
      this.onVerifyOtp();
    }
  }
}