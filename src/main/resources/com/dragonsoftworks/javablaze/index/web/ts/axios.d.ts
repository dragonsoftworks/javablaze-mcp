export interface AxiosRequestConfig<D> {
  url?: string;
  data?: D;
}

export interface AxiosResponse<T> {
  data: T;
  status: number;
  statusText: string;
  headers: any;
  config: any;
}

export interface AxiosError<T> {
  response?: AxiosResponse<T>;
  message: string;
}

export interface AxiosInstance {
  <T>(urlOrConfig: any, config?: any): Promise<AxiosResponse<T>>;
  request<T>(config: any): Promise<AxiosResponse<T>>;
  get<T>(url: string, config?: any): Promise<AxiosResponse<T>>;
  delete<T>(url: string, config?: any): Promise<AxiosResponse<T>>;
  head<T>(url: string, config?: any): Promise<AxiosResponse<T>>;
  options<T>(url: string, config?: any): Promise<AxiosResponse<T>>;
  post<T>(url: string, data?: any, config?: any): Promise<AxiosResponse<T>>;
  put<T>(url: string, data?: any, config?: any): Promise<AxiosResponse<T>>;
  patch<T>(url: string, data?: any, config?: any): Promise<AxiosResponse<T>>;
  postForm<T>(url: string, data?: any, config?: any): Promise<AxiosResponse<T>>;
  putForm<T>(url: string, data?: any, config?: any): Promise<AxiosResponse<T>>;
  patchForm<T>(url: string, data?: any, config?: any): Promise<AxiosResponse<T>>;
}

export interface AxiosStatic extends AxiosInstance {
  <T>(urlOrConfig: any, config?: any): Promise<AxiosResponse<T>>;
  create(config?: any): AxiosInstance;
}

declare const axios: AxiosStatic;
export default axios;
